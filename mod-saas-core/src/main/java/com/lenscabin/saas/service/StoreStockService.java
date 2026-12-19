package com.lenscabin.saas.service;

import com.lenscabin.common.entity.*;
import com.lenscabin.common.repository.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.format.DateTimeFormatter;
import java.util.*;

/**
 * 门店库存服务 (PH1-12): 统一镜架+镜片库存, 入库/出库/盘点/低库存预警,
 * 配镜单发货自动扣库存。
 *
 * 镜架库存以 lc_store_frame_inventory 为唯一口径（与 POS 收银、采购入库共用），
 * 镜片库存使用 lc_store_inventory；盘点清单与低库存预警合并两个来源。
 */
@Service
public class StoreStockService {

    public static final String TYPE_FRAME = "FRAME";
    public static final String TYPE_LENS = "LENS";
    public static final int LOW_STOCK_THRESHOLD = 3;

    private static final DateTimeFormatter DT_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

    private final StoreInventoryRepository invRepo;
    private final StoreFrameInventoryRepository frameInvRepo;
    private final StockInLogRepository inLogRepo;
    private final StockOutLogRepository outLogRepo;
    private final MerchantProductRepository frameRepo;
    private final LensProductRepository lensRepo;
    private final NotificationService notificationService;

    public StoreStockService(StoreInventoryRepository invRepo,
                             StoreFrameInventoryRepository frameInvRepo,
                             StockInLogRepository inLogRepo,
                             StockOutLogRepository outLogRepo,
                             MerchantProductRepository frameRepo,
                             LensProductRepository lensRepo,
                             NotificationService notificationService) {
        this.invRepo = invRepo;
        this.frameInvRepo = frameInvRepo;
        this.inLogRepo = inLogRepo;
        this.outLogRepo = outLogRepo;
        this.frameRepo = frameRepo;
        this.lensRepo = lensRepo;
        this.notificationService = notificationService;
    }

    /** 入库（镜架写 lc_store_frame_inventory，镜片写 lc_store_inventory） */
    @Transactional
    public void stockIn(Long storeId, Long frameId, Long lensId, int qty,
                        String supplier, String batchNo, String location, String operator) {
        String skuType = resolveType(frameId, lensId);
        Long skuId = frameId != null ? frameId : lensId;
        String name = skuName(skuType, skuId);

        if (TYPE_FRAME.equals(skuType)) {
            StoreFrameInventory inv = frameInvRepo.findByStoreIdAndFrameId(storeId, skuId)
                    .orElseGet(() -> {
                        StoreFrameInventory i = new StoreFrameInventory();
                        i.setStoreId(storeId);
                        i.setFrameId(skuId);
                        i.setQuantity(0);
                        i.setStatus("ACTIVE");
                        return i;
                    });
            inv.setFrameName(name);
            inv.setQuantity((inv.getQuantity() == null ? 0 : inv.getQuantity()) + qty);
            frameInvRepo.save(inv);
        } else {
            StoreInventory inv = invRepo.findByStoreIdAndSkuTypeAndSkuId(storeId, skuType, skuId)
                    .orElseGet(() -> {
                        StoreInventory i = new StoreInventory();
                        i.setStoreId(storeId);
                        i.setSkuType(skuType);
                        i.setSkuId(skuId);
                        i.setQuantity(0);
                        return i;
                    });
            inv.setSkuName(name);
            inv.setQuantity(inv.getQuantity() + qty);
            if (location != null && !location.isBlank()) inv.setLocation(location);
            invRepo.save(inv);
        }

        StockInLog log = new StockInLog();
        log.setStoreId(storeId);
        log.setSkuType(skuType);
        log.setSkuId(skuId);
        log.setSkuName(name);
        log.setQty(qty);
        log.setSupplier(supplier);
        log.setBatchNo(batchNo);
        log.setLocation(location);
        log.setOperator(operator);
        inLogRepo.save(log);
    }

    /** 出库 (库存不足抛 IllegalStateException) */
    @Transactional
    public void stockOut(Long storeId, Long frameId, Long lensId, int qty,
                         Long orderId, String reason, String operator) {
        String skuType = resolveType(frameId, lensId);
        Long skuId = frameId != null ? frameId : lensId;
        String name;

        if (TYPE_FRAME.equals(skuType)) {
            StoreFrameInventory inv = frameInvRepo.findByStoreIdAndFrameId(storeId, skuId)
                    .orElseThrow(() -> new IllegalStateException("该镜架无库存记录"));
            int before = inv.getQuantity() == null ? 0 : inv.getQuantity();
            if (before < qty) {
                throw new IllegalStateException("库存不足: 当前 " + before + ", 需出库 " + qty);
            }
            name = inv.getFrameName() != null ? inv.getFrameName() : skuName(TYPE_FRAME, skuId);
            inv.setQuantity(before - qty);
            frameInvRepo.save(inv);
            maybeNotifyLowStock(storeId, name, before, before - qty);
        } else {
            StoreInventory inv = invRepo.findByStoreIdAndSkuTypeAndSkuId(storeId, skuType, skuId)
                    .orElseThrow(() -> new IllegalStateException("该SKU无库存记录"));
            int before = inv.getQuantity();
            if (before < qty) {
                throw new IllegalStateException("库存不足: 当前 " + before + ", 需出库 " + qty);
            }
            inv.setQuantity(before - qty);
            invRepo.save(inv);
            name = inv.getSkuName();
            maybeNotifyLowStock(storeId, name, before, inv.getQuantity());
        }

        StockOutLog log = new StockOutLog();
        log.setStoreId(storeId);
        log.setSkuType(skuType);
        log.setSkuId(skuId);
        log.setSkuName(name);
        log.setQty(qty);
        log.setOrderId(orderId);
        log.setReason(reason);
        log.setOperator(operator);
        outLogRepo.save(log);
    }

    /**
     * 配镜单发货/完成时自动扣镜片库存。
     * 镜架库存在 POS 下单时已由 StorePosService 扣减，此处不再重复扣镜架；
     * 镜片无库存记录或不足时跳过，不阻断订单流程。
     */
    @Transactional
    public void deductForOrder(SpectacleOrder order) {
        if (order.getLensId() != null) {
            deductLensQuietly(order.getStoreId(), order.getLensId(), order.getId());
        }
    }

    private void deductLensQuietly(Long storeId, Long skuId, Long orderId) {
        invRepo.findByStoreIdAndSkuTypeAndSkuId(storeId, TYPE_LENS, skuId).ifPresent(inv -> {
            if (inv.getQuantity() <= 0) return;
            int before = inv.getQuantity();
            inv.setQuantity(before - 1);
            invRepo.save(inv);
            maybeNotifyLowStock(storeId, inv.getSkuName(), before, inv.getQuantity());
            StockOutLog log = new StockOutLog();
            log.setStoreId(storeId);
            log.setSkuType(TYPE_LENS);
            log.setSkuId(skuId);
            log.setSkuName(inv.getSkuName());
            log.setQty(1);
            log.setOrderId(orderId);
            log.setReason("配镜单发货自动扣减");
            log.setOperator("system");
            outLogRepo.save(log);
        });
    }

    /** 盘点清单（镜架取 lc_store_frame_inventory，镜片取 lc_store_inventory） */
    public List<Map<String, Object>> checkList(Long storeId) {
        List<Map<String, Object>> list = new ArrayList<>();
        Set<Long> frameIds = new HashSet<>();

        for (StoreFrameInventory inv : frameInvRepo.findByStoreId(storeId)) {
            frameIds.add(inv.getFrameId());
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("skuId", inv.getFrameId());
            m.put("skuType", TYPE_FRAME);
            m.put("name", inv.getFrameName() != null ? inv.getFrameName()
                    : skuName(TYPE_FRAME, inv.getFrameId()));
            m.put("systemQty", inv.getQuantity() == null ? 0 : inv.getQuantity());
            m.put("actualQty", inv.getQuantity() == null ? 0 : inv.getQuantity());
            m.put("location", "—");
            m.put("updatedAt", inv.getUpdatedAt() != null ? inv.getUpdatedAt().format(DT_FMT) : null);
            list.add(m);
        }

        for (StoreInventory inv : invRepo.findByStoreId(storeId)) {
            // 镜架已由 lc_store_frame_inventory 统一展现，跳过历史重复镜架记录
            if (TYPE_FRAME.equals(inv.getSkuType()) && frameIds.contains(inv.getSkuId())) continue;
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

    /** 低库存预警 (qty ≤ threshold)，合并镜架与镜片两个库存表 */
    public List<Map<String, Object>> lowStockAlerts(Long storeId, int threshold) {
        List<Map<String, Object>> list = new ArrayList<>();
        Set<Long> frameIds = new HashSet<>();

        for (StoreFrameInventory inv : frameInvRepo.findByStoreId(storeId)) {
            frameIds.add(inv.getFrameId());
            int qty = inv.getQuantity() == null ? 0 : inv.getQuantity();
            if (qty <= threshold) {
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("skuId", inv.getFrameId());
                m.put("skuType", TYPE_FRAME);
                m.put("name", inv.getFrameName() != null ? inv.getFrameName()
                        : skuName(TYPE_FRAME, inv.getFrameId()));
                m.put("qty", qty);
                list.add(m);
            }
        }

        for (StoreInventory inv : invRepo.findByStoreIdAndQuantityLessThanEqual(storeId, threshold)) {
            if (TYPE_FRAME.equals(inv.getSkuType()) && frameIds.contains(inv.getSkuId())) continue;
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
    private void maybeNotifyLowStock(Long storeId, String skuName, int before, int after) {
        if (before > LOW_STOCK_THRESHOLD && after <= LOW_STOCK_THRESHOLD) {
            try {
                notificationService.sendStockLow(storeId, skuName, after);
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
