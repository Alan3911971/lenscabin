package com.lenscabin.saas.service;

import com.lenscabin.common.entity.*;
import com.lenscabin.common.repository.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;

/**
 * 门店库存服务 (PH1-12): 统一镜架+镜片库存, 入库/出库/盘点/低库存预警,
 * 配镜单发货自动扣库存。
 */
@Service
public class StoreStockService {

    public static final String TYPE_FRAME = "FRAME";
    public static final String TYPE_LENS = "LENS";
    public static final int LOW_STOCK_THRESHOLD = 3;

    private final StoreInventoryRepository invRepo;
    private final StockInLogRepository inLogRepo;
    private final StockOutLogRepository outLogRepo;
    private final MerchantProductRepository frameRepo;
    private final LensProductRepository lensRepo;
    private final NotificationService notificationService;

    public StoreStockService(StoreInventoryRepository invRepo,
                             StockInLogRepository inLogRepo,
                             StockOutLogRepository outLogRepo,
                             MerchantProductRepository frameRepo,
                             LensProductRepository lensRepo,
                             NotificationService notificationService) {
        this.invRepo = invRepo;
        this.inLogRepo = inLogRepo;
        this.outLogRepo = outLogRepo;
        this.frameRepo = frameRepo;
        this.lensRepo = lensRepo;
        this.notificationService = notificationService;
    }

    /** 入库 */
    @Transactional
    public StoreInventory stockIn(Long storeId, Long frameId, Long lensId, int qty,
                                  String supplier, String batchNo, String location, String operator) {
        String skuType = resolveType(frameId, lensId);
        Long skuId = frameId != null ? frameId : lensId;
        StoreInventory inv = invRepo.findByStoreIdAndSkuTypeAndSkuId(storeId, skuType, skuId)
                .orElseGet(() -> {
                    StoreInventory i = new StoreInventory();
                    i.setStoreId(storeId);
                    i.setSkuType(skuType);
                    i.setSkuId(skuId);
                    i.setSkuName(skuName(skuType, skuId));
                    i.setQuantity(0);
                    return i;
                });
        inv.setSkuName(skuName(skuType, skuId));
        inv.setQuantity(inv.getQuantity() + qty);
        if (location != null && !location.isBlank()) inv.setLocation(location);
        invRepo.save(inv);

        StockInLog log = new StockInLog();
        log.setStoreId(storeId);
        log.setSkuType(skuType);
        log.setSkuId(skuId);
        log.setSkuName(inv.getSkuName());
        log.setQty(qty);
        log.setSupplier(supplier);
        log.setBatchNo(batchNo);
        log.setLocation(location);
        log.setOperator(operator);
        inLogRepo.save(log);
        return inv;
    }

    /** 出库 (库存不足抛 IllegalStateException) */
    @Transactional
    public StoreInventory stockOut(Long storeId, Long frameId, Long lensId, int qty,
                                   Long orderId, String reason, String operator) {
        String skuType = resolveType(frameId, lensId);
        Long skuId = frameId != null ? frameId : lensId;
        StoreInventory inv = invRepo.findByStoreIdAndSkuTypeAndSkuId(storeId, skuType, skuId)
                .orElseThrow(() -> new IllegalStateException("该SKU无库存记录"));
        if (inv.getQuantity() < qty) {
            throw new IllegalStateException("库存不足: 当前 " + inv.getQuantity() + ", 需出库 " + qty);
        }
        int before = inv.getQuantity();
        inv.setQuantity(before - qty);
        invRepo.save(inv);
        maybeNotifyLowStock(storeId, inv, before, inv.getQuantity());

        StockOutLog log = new StockOutLog();
        log.setStoreId(storeId);
        log.setSkuType(skuType);
        log.setSkuId(skuId);
        log.setSkuName(inv.getSkuName());
        log.setQty(qty);
        log.setOrderId(orderId);
        log.setReason(reason);
        log.setOperator(operator);
        outLogRepo.save(log);
        return inv;
    }

    /**
     * 配镜单发货/完成时自动扣库存 (镜架+镜片各扣1)。
     * 容错: 无库存记录或不足时跳过不阻断订单流程。
     */
    @Transactional
    public void deductForOrder(SpectacleOrder order) {
        if (order.getFrameId() != null) {
            deductQuietly(order.getStoreId(), TYPE_FRAME, order.getFrameId(), order.getId());
        }
        if (order.getLensId() != null) {
            deductQuietly(order.getStoreId(), TYPE_LENS, order.getLensId(), order.getId());
        }
    }

    private void deductQuietly(Long storeId, String skuType, Long skuId, Long orderId) {
        invRepo.findByStoreIdAndSkuTypeAndSkuId(storeId, skuType, skuId).ifPresent(inv -> {
            if (inv.getQuantity() <= 0) return;
            int before = inv.getQuantity();
            inv.setQuantity(before - 1);
            invRepo.save(inv);
            maybeNotifyLowStock(storeId, inv, before, inv.getQuantity());
            StockOutLog log = new StockOutLog();
            log.setStoreId(storeId);
            log.setSkuType(skuType);
            log.setSkuId(skuId);
            log.setSkuName(inv.getSkuName());
            log.setQty(1);
            log.setOrderId(orderId);
            log.setReason("配镜单发货自动扣减");
            log.setOperator("system");
            outLogRepo.save(log);
        });
    }

    /** 盘点清单 */
    public List<Map<String, Object>> checkList(Long storeId) {
        List<Map<String, Object>> list = new ArrayList<>();
        for (StoreInventory inv : invRepo.findByStoreId(storeId)) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("skuId", inv.getSkuId());
            m.put("skuType", inv.getSkuType());
            m.put("name", inv.getSkuName());
            m.put("systemQty", inv.getQuantity());
            m.put("actualQty", inv.getQuantity());
            m.put("location", inv.getLocation());
            list.add(m);
        }
        return list;
    }

    /** 低库存预警 (qty ≤ threshold) */
    public List<Map<String, Object>> lowStockAlerts(Long storeId, int threshold) {
        List<Map<String, Object>> list = new ArrayList<>();
        for (StoreInventory inv : invRepo.findByStoreIdAndQuantityLessThanEqual(storeId, threshold)) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("skuId", inv.getSkuId());
            m.put("skuType", inv.getSkuType());
            m.put("name", inv.getSkuName());
            m.put("qty", inv.getQuantity());
            list.add(m);
        }
        return list;
    }

    /** 低库存触发通知 (PH1-21): 仅当库存从 >3 跨过阈值进入 ≤3 时发一次, 避免持续刷屏 */
    private void maybeNotifyLowStock(Long storeId, StoreInventory inv, int before, int after) {
        if (before > LOW_STOCK_THRESHOLD && after <= LOW_STOCK_THRESHOLD) {
            try {
                notificationService.sendStockLow(storeId, inv.getSkuName(), after);
            } catch (Exception e) {
                // 通知失败不影响出库主流程
            }
        }
    }

    private String resolveType(Long frameId, Long lensId) {
        if (frameId != null && lensId != null) {
            throw new IllegalArgumentException("frameId 与 lensId 只能传一个");
        }
        if (frameId == null && lensId == null) {
            throw new IllegalArgumentException("frameId 或 lensId 必须传一个");
        }
        return frameId != null ? TYPE_FRAME : TYPE_LENS;
    }

    private String skuName(String skuType, Long skuId) {
        if (TYPE_FRAME.equals(skuType)) {
            return frameRepo.findById(skuId).map(MerchantProduct::getName).orElse("镜架#" + skuId);
        }
        return lensRepo.findById(skuId).map(LensProduct::getName).orElse("镜片#" + skuId);
    }
}
