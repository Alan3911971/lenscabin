package com.lenscabin.merchant.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.lenscabin.common.entity.*;
import com.lenscabin.common.repository.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 库存调拨服务
 * 总仓/门店A 出库 → 门店B 确认 → 自动入库
 * 使用 lc_store_frame_inventory 表管理库存
 */
@Service
public class TransferService {

    private static final Logger log = LoggerFactory.getLogger(TransferService.class);

    private final TransferOrderRepository transferRepo;
    private final StoreFrameInventoryRepository frameInvRepo;
    private final StoreInventoryLogRepository logRepo;
    private final StoreRepository storeRepo;
    private final SettlementRepository settlementRepo;
    private final ObjectMapper objectMapper;

    public TransferService(TransferOrderRepository transferRepo,
                           StoreFrameInventoryRepository frameInvRepo,
                           StoreInventoryLogRepository logRepo,
                           StoreRepository storeRepo,
                           SettlementRepository settlementRepo,
                           ObjectMapper objectMapper) {
        this.transferRepo = transferRepo;
        this.frameInvRepo = frameInvRepo;
        this.logRepo = logRepo;
        this.storeRepo = storeRepo;
        this.settlementRepo = settlementRepo;
        this.objectMapper = objectMapper;
    }

    /**
     * 创建调拨出库单（从fromStore出库到toStore）
     * 立即扣减fromStore库存，状态为PENDING待toStore确认
     */
    @Transactional
    public TransferOrder createTransfer(Long fromStoreId, Long toStoreId, String itemsJson,
                                        String remark, String operator) throws Exception {
        // 校验门店
        Store fromStore = storeRepo.findById(fromStoreId)
                .orElseThrow(() -> new RuntimeException("调出门店不存在"));
        Store toStore = storeRepo.findById(toStoreId)
                .orElseThrow(() -> new RuntimeException("调入门店不存在"));

        if (fromStoreId.equals(toStoreId)) {
            throw new RuntimeException("调出门店和调入门店不能相同");
        }

        // 解析商品列表，扣减调出门店库存
        JsonNode items = objectMapper.readTree(itemsJson);
        int totalQty = 0;
        BigDecimal totalAmount = BigDecimal.ZERO;

        for (JsonNode item : items) {
            Long productId = item.has("productId") ? item.get("productId").asLong() :
                    (item.has("id") ? item.get("id").asLong() : null);
            int qty = item.has("quantity") ? item.get("quantity").asInt(1) : 1;
            BigDecimal price = item.has("costPrice") ? BigDecimal.valueOf(item.get("costPrice").asDouble(0)) :
                    (item.has("price") ? BigDecimal.valueOf(item.get("price").asDouble(0)) : BigDecimal.ZERO);

            if (productId == null) continue;

            // 扣减调出门店库存（使用 lc_store_frame_inventory）
            StoreFrameInventory inv = frameInvRepo.findByStoreIdAndFrameId(fromStoreId, productId)
                    .orElse(null);
            if (inv == null) {
                String productName = item.has("productName") ? item.get("productName").asText() : "商品" + productId;
                throw new RuntimeException("调出门店库存中不存在: " + productName);
            }
            int beforeQty = inv.getQuantity() != null ? inv.getQuantity() : 0;
            if (beforeQty < qty) {
                throw new RuntimeException("库存不足: " + inv.getFrameName() + " 当前库存" + beforeQty + "，需要" + qty);
            }

            inv.setQuantity(beforeQty - qty);
            frameInvRepo.save(inv);

            // 记录出库日志
            StoreInventoryLog outLog = new StoreInventoryLog();
            outLog.setStoreId(fromStoreId);
            outLog.setFrameId(productId);
            outLog.setFrameName(inv.getFrameName());
            outLog.setOperationType("OUTBOUND");
            outLog.setQuantity(-qty);
            outLog.setBeforeQuantity(beforeQty);
            outLog.setAfterQuantity(beforeQty - qty);
            outLog.setRemark("调拨出库至" + toStore.getStoreName());
            outLog.setOperator(operator != null ? operator : "系统");
            logRepo.save(outLog);

            totalQty += qty;
            totalAmount = totalAmount.add(price.multiply(BigDecimal.valueOf(qty)));
        }

        // 创建调拨单
        TransferOrder order = new TransferOrder();
        order.setTransferNo("DB" + System.currentTimeMillis());
        order.setFromStoreId(fromStoreId);
        order.setToStoreId(toStoreId);
        order.setFromStoreName(fromStore.getStoreName());
        order.setToStoreName(toStore.getStoreName());
        order.setItemsJson(itemsJson);
        order.setTotalQty(totalQty);
        order.setTotalAmount(totalAmount);
        order.setStatus("PENDING");
        order.setRemark(remark);
        order.setCreatedBy(operator);
        order.setOutboundAt(LocalDateTime.now());
        transferRepo.save(order);

        log.info("调拨出库成功: {} 从门店{} 到门店{}, 数量{}", order.getTransferNo(), fromStoreId, toStoreId, totalQty);
        return order;
    }

    /**
     * 门店确认入库
     * 增加toStore库存，状态改为CONFIRMED
     */
    @Transactional
    public TransferOrder confirmTransfer(Long transferId, String operator) throws Exception {
        TransferOrder order = transferRepo.findById(transferId)
                .orElseThrow(() -> new RuntimeException("调拨单不存在"));

        if (!"PENDING".equals(order.getStatus())) {
            throw new RuntimeException("调拨单状态不是待确认，当前状态: " + order.getStatus());
        }

        // 解析商品列表，增加调入门店库存
        JsonNode items = objectMapper.readTree(order.getItemsJson());

        for (JsonNode item : items) {
            Long productId = item.has("productId") ? item.get("productId").asLong() :
                    (item.has("id") ? item.get("id").asLong() : null);
            int qty = item.has("quantity") ? item.get("quantity").asInt(1) : 1;
            String productName = item.has("productName") ? item.get("productName").asText() :
                    (item.has("name") ? item.get("name").asText() : "商品" + productId);

            if (productId == null) continue;

            // 增加调入门店库存（使用 lc_store_frame_inventory）
            StoreFrameInventory inv = frameInvRepo.findByStoreIdAndFrameId(order.getToStoreId(), productId)
                    .orElse(null);
            int beforeQty;
            if (inv == null) {
                // 门店没有该商品，创建库存记录
                inv = new StoreFrameInventory();
                inv.setStoreId(order.getToStoreId());
                inv.setFrameId(productId);
                inv.setFrameName(productName);
                inv.setQuantity(qty);
                inv.setStatus("ACTIVE");
                beforeQty = 0;
            } else {
                beforeQty = inv.getQuantity() != null ? inv.getQuantity() : 0;
                inv.setQuantity(beforeQty + qty);
            }
            frameInvRepo.save(inv);

            // 记录入库日志
            StoreInventoryLog inLog = new StoreInventoryLog();
            inLog.setStoreId(order.getToStoreId());
            inLog.setFrameId(productId);
            inLog.setFrameName(productName);
            inLog.setOperationType("INBOUND");
            inLog.setQuantity(qty);
            inLog.setBeforeQuantity(beforeQty);
            inLog.setAfterQuantity(beforeQty + qty);
            inLog.setRemark("调拨入库自" + order.getFromStoreName());
            inLog.setOperator(operator != null ? operator : "系统");
            logRepo.save(inLog);
        }

        // 更新调拨单状态
        order.setStatus("CONFIRMED");
        order.setConfirmedBy(operator);
        order.setConfirmedAt(LocalDateTime.now());
        order.setInboundAt(LocalDateTime.now());
        transferRepo.save(order);

        log.info("调拨入库确认成功: {} 门店{}入库数量{}", order.getTransferNo(), order.getToStoreId(), order.getTotalQty());
        return order;
    }

    /**
     * 取消调拨单（回滚调出门店库存）
     */
    @Transactional
    public TransferOrder cancelTransfer(Long transferId, String operator) throws Exception {
        TransferOrder order = transferRepo.findById(transferId)
                .orElseThrow(() -> new RuntimeException("调拨单不存在"));

        if (!"PENDING".equals(order.getStatus())) {
            throw new RuntimeException("只有待确认的调拨单可以取消");
        }

        // 回滚调出门店库存
        JsonNode items = objectMapper.readTree(order.getItemsJson());
        for (JsonNode item : items) {
            Long productId = item.has("productId") ? item.get("productId").asLong() :
                    (item.has("id") ? item.get("id").asLong() : null);
            int qty = item.has("quantity") ? item.get("quantity").asInt(1) : 1;

            if (productId == null) continue;

            StoreFrameInventory inv = frameInvRepo.findByStoreIdAndFrameId(order.getFromStoreId(), productId)
                    .orElse(null);
            if (inv != null) {
                int beforeQty = inv.getQuantity() != null ? inv.getQuantity() : 0;
                inv.setQuantity(beforeQty + qty);
                frameInvRepo.save(inv);

                // 记录回滚日志
                StoreInventoryLog rollbackLog = new StoreInventoryLog();
                rollbackLog.setStoreId(order.getFromStoreId());
                rollbackLog.setFrameId(productId);
                rollbackLog.setFrameName(inv.getFrameName());
                rollbackLog.setOperationType("INBOUND");
                rollbackLog.setQuantity(qty);
                rollbackLog.setBeforeQuantity(beforeQty);
                rollbackLog.setAfterQuantity(beforeQty + qty);
                rollbackLog.setRemark("调拨取消回滚");
                rollbackLog.setOperator(operator != null ? operator : "系统");
                logRepo.save(rollbackLog);
            }
        }

        order.setStatus("CANCELLED");
        order.setConfirmedBy(operator);
        order.setConfirmedAt(LocalDateTime.now());
        transferRepo.save(order);

        log.info("调拨单取消成功: {}", order.getTransferNo());
        return order;
    }

    /** 查询门店待确认的调入调拨单 */
    public List<TransferOrder> getPendingInbound(Long storeId) {
        return transferRepo.findByToStoreIdAndStatusOrderByCreatedAtDesc(storeId, "PENDING");
    }

    /** 查询门店调出的调拨单 */
    public List<TransferOrder> getOutboundTransfers(Long storeId) {
        return transferRepo.findByFromStoreIdOrderByCreatedAtDesc(storeId);
    }

    /** 查询门店调入的调拨单 */
    public List<TransferOrder> getInboundTransfers(Long storeId) {
        return transferRepo.findByToStoreIdOrderByCreatedAtDesc(storeId);
    }

    /** 查询所有调拨单（商家后台） */
    public List<TransferOrder> getAllTransfers() {
        return transferRepo.findAllByOrderByCreatedAtDesc();
    }

    /**
     * 商家线下收到款后点「完成结算」：核销已确认入库的调拨单并写入结算流水
     * 只改结算状态与金额，不自动动钱包或积分；支持部分结算，结清后不可重复操作
     */
    @Transactional
    public TransferOrder completeSettlement(Long transferId, BigDecimal amount, String payMethod,
                                            String remark, String operator) {
        TransferOrder order = transferRepo.findById(transferId)
                .orElseThrow(() -> new RuntimeException("调拨单不存在"));
        if (!"CONFIRMED".equals(order.getStatus())) {
            throw new RuntimeException("只有门店已确认入库的调拨单才能结算");
        }
        if ("SETTLED".equals(order.getSettlementStatus())) {
            throw new RuntimeException("该调拨单已完成结算，请勿重复操作");
        }
        BigDecimal total = order.getTotalAmount() != null ? order.getTotalAmount() : BigDecimal.ZERO;
        BigDecimal paid = order.getSettledAmount() != null ? order.getSettledAmount() : BigDecimal.ZERO;
        BigDecimal remain = total.subtract(paid);
        if (amount == null || amount.compareTo(BigDecimal.ZERO) <= 0) {
            throw new RuntimeException("结算金额必须大于 0");
        }
        if (amount.compareTo(remain) > 0) {
            throw new RuntimeException("结算金额不能超过待结算金额 ¥" + remain);
        }
        BigDecimal newPaid = paid.add(amount);
        order.setSettledAmount(newPaid);
        order.setSettlementStatus(newPaid.compareTo(total) >= 0 ? "SETTLED" : "UNSETTLED");
        order.setSettledAt(LocalDateTime.now());
        order.setSettledBy(operator);
        order.setPayMethod(payMethod);
        transferRepo.save(order);

        Settlement settlement = new Settlement();
        settlement.setStoreId(order.getToStoreId());
        settlement.setFactoryId(order.getFromStoreId());
        settlement.setSettlementNo("JS" + System.currentTimeMillis());
        settlement.setSettlementType("TRANSFER");
        settlement.setTotalAmount(amount);
        settlement.setPaidAmount(amount);
        settlement.setStatus("PAID");
        settlement.setPeriod(LocalDateTime.now().format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM")));
        settlement.setCreatedAt(LocalDateTime.now());
        settlement.setPaidAt(LocalDateTime.now());
        settlement.setPaidBy(operator);
        settlement.setCreatedBy(operator);
        settlement.setRemark((remark != null && !remark.trim().isEmpty() ? remark.trim() + " · " : "")
                + "调拨单 " + order.getTransferNo() + " 线下收款完成结算");
        settlementRepo.save(settlement);

        log.info("调拨单线下完成结算: {} 门店{} 金额{} 方式{}", order.getTransferNo(), order.getToStoreId(), amount, payMethod);
        return order;
    }
}
