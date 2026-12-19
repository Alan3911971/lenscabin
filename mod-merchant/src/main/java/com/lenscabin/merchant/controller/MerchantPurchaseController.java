package com.lenscabin.merchant.controller;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.lenscabin.common.entity.*;
import com.lenscabin.common.repository.*;
import com.lenscabin.merchant.config.MerchantSessionUtils;
import com.lenscabin.saas.service.PurchasePaymentService;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;
import java.util.stream.Collectors;

/**
 * 商家后台 — 门店采购订单管理 API
 * 汇总各门店采购申请 → 转工单 → 出库发货 → 付款管理
 * 纯 JSON API,与 PROC-7/8 前端 fetch + mock 降级架构对齐
 */
@RestController
@RequestMapping("/merchant/store-purchases")
public class MerchantPurchaseController {

    private final PurchaseOrderRepository purchaseOrderRepo;
    private final MerchantWorkOrderRepository workOrderRepo;
    private final StockOutLogRepository stockOutLogRepo;
    private final StoreInventoryRepository inventoryRepo;
    private final StoreRepository storeRepo;
    private final PurchasePaymentService purchasePaymentService;
    private final ObjectMapper objectMapper = new ObjectMapper();

    public MerchantPurchaseController(PurchaseOrderRepository purchaseOrderRepo,
                                       MerchantWorkOrderRepository workOrderRepo,
                                       StockOutLogRepository stockOutLogRepo,
                                       StoreInventoryRepository inventoryRepo,
                                       StoreRepository storeRepo,
                                       PurchasePaymentService purchasePaymentService) {
        this.purchaseOrderRepo = purchaseOrderRepo;
        this.workOrderRepo = workOrderRepo;
        this.stockOutLogRepo = stockOutLogRepo;
        this.inventoryRepo = inventoryRepo;
        this.storeRepo = storeRepo;
        this.purchasePaymentService = purchasePaymentService;
    }

    // ==================== 采购汇总列表 ====================

    @GetMapping
    public Map<String, Object> list(@RequestParam(required = false) String status,
                                    @RequestParam(required = false) Long storeId) {
        Long factoryId = MerchantSessionUtils.currentFactoryId();
        Set<Long> storeIds = storeRepo.findByFactoryId(factoryId)
                .stream().map(Store::getId).collect(Collectors.toSet());

        List<PurchaseOrder> all = purchaseOrderRepo.findAll().stream()
                .filter(po -> storeIds.contains(po.getStoreId()))
                .sorted((a, b) -> b.getCreatedAt().compareTo(a.getCreatedAt()))
                .collect(Collectors.toList());

        if (status != null && !status.isEmpty()) {
            all.removeIf(po -> !status.equals(po.getStatus()));
        }
        if (storeId != null) {
            all.removeIf(po -> !storeId.equals(po.getStoreId()));
        }

        // store name map
        Map<Long, String> storeNames = storeRepo.findByFactoryId(factoryId).stream()
                .collect(Collectors.toMap(Store::getId, Store::getStoreName, (a, b) -> a));

        // 组装响应
        List<Map<String, Object>> orderList = all.stream().map(po -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", po.getId());
            m.put("orderNo", po.getOrderNo());
            m.put("storeId", po.getStoreId());
            m.put("storeName", storeNames.getOrDefault(po.getStoreId(), ""));
            m.put("supplierName", po.getSupplierName());
            m.put("status", po.getStatus());
            m.put("paymentStatus", po.getPaymentStatus());
            m.put("settlementType", po.getSettlementType());
            m.put("totalAmount", po.getTotalAmount());
            m.put("paymentAmount", po.getPaymentAmount());
            // 别名,对齐前端付款页 .paidAmount
            m.put("paidAmount", po.getPaymentAmount());
            m.put("workOrderId", po.getWorkOrderId());
            m.put("createdAt", po.getCreatedAt());
            m.put("logisticsCompany", po.getLogisticsCompany());
            m.put("trackingNo", po.getTrackingNo());
            m.put("shippedAt", po.getShippedAt());
            m.put("receivedAt", po.getReceivedAt());
            // 解析 items 摘要
            try {
                List<Map<String, Object>> items = objectMapper.readValue(
                    po.getItems(), new TypeReference<List<Map<String, Object>>>() {});
                m.put("itemCount", items.size());
                m.put("items", items);
            } catch (Exception e) {
                m.put("itemCount", 0);
                m.put("items", List.of());
            }
            return m;
        }).collect(Collectors.toList());

        List<Map<String, Object>> storeList = storeRepo.findByFactoryId(factoryId).stream()
                .map(s -> Map.<String, Object>of(
                    "id", s.getId(),
                    "storeName", s.getStoreName()))
                .collect(Collectors.toList());

        return Map.of(
            "success", true,
            "orders", orderList,
            "stores", storeList);
    }

    // ==================== 采购单详情 ====================

    @GetMapping("/{id}")
    public Map<String, Object> detail(@PathVariable Long id) {
        Long factoryId = MerchantSessionUtils.currentFactoryId();
        PurchaseOrder po = purchaseOrderRepo.findById(id)
                .orElseThrow(() -> new RuntimeException("采购单不存在"));
        Set<Long> storeIds = storeRepo.findByFactoryId(factoryId).stream()
                .map(Store::getId).collect(Collectors.toSet());
        if (!storeIds.contains(po.getStoreId())) {
            throw new RuntimeException("无权访问");
        }

        Store store = storeRepo.findById(po.getStoreId()).orElse(null);
        List<Map<String, Object>> items;
        try {
            items = objectMapper.readValue(po.getItems(), new TypeReference<List<Map<String, Object>>>() {});
        } catch (Exception e) {
            items = List.of();
        }

        MerchantWorkOrder workOrder = po.getWorkOrderId() != null
                ? workOrderRepo.findById(po.getWorkOrderId()).orElse(null) : null;

        // 订单摘要(对齐 list 字段,前端直接 .storeName)
        Map<String, Object> orderSummary = new LinkedHashMap<>();
        orderSummary.put("id", po.getId());
        orderSummary.put("orderNo", po.getOrderNo());
        orderSummary.put("storeId", po.getStoreId());
        orderSummary.put("storeName", store != null ? store.getStoreName() : "");
        orderSummary.put("supplierName", po.getSupplierName());
        orderSummary.put("status", po.getStatus());
        orderSummary.put("paymentStatus", po.getPaymentStatus());
        orderSummary.put("settlementType", po.getSettlementType());
        orderSummary.put("totalAmount", po.getTotalAmount());
        orderSummary.put("paymentAmount", po.getPaymentAmount());
        // 别名,对齐前端付款页 .paidAmount
        orderSummary.put("paidAmount", po.getPaymentAmount());
        orderSummary.put("workOrderId", po.getWorkOrderId());
        orderSummary.put("createdAt", po.getCreatedAt());
        orderSummary.put("logisticsCompany", po.getLogisticsCompany());
        orderSummary.put("trackingNo", po.getTrackingNo());
        orderSummary.put("shippedAt", po.getShippedAt());
        orderSummary.put("receivedAt", po.getReceivedAt());

        Map<String, Object> resp = new LinkedHashMap<>();
        resp.put("success", true);
        resp.put("order", orderSummary);
        resp.put("items", items);
        resp.put("store", store);
        resp.put("workOrder", workOrder);
        // 付款流水(新→旧)
        resp.put("paymentHistory", purchasePaymentService.listByPurchaseOrder(id));
        return resp;
    }

    // ==================== 转工单 ====================

    @PostMapping("/{id}/convert-to-work-order")
    public Map<String, Object> convertToWorkOrder(@PathVariable Long id) {
        Long factoryId = MerchantSessionUtils.currentFactoryId();
        try {
            PurchaseOrder po = purchaseOrderRepo.findById(id)
                    .orElseThrow(() -> new RuntimeException("采购单不存在"));
            if (!"PENDING".equals(po.getStatus())) {
                return Map.of("success", false, "error", "仅待处理状态的采购单可转工单");
            }

            MerchantWorkOrder wo = new MerchantWorkOrder();
            wo.setFactoryId(factoryId);
            wo.setWorkOrderNo("WO" + UUID.randomUUID().toString().substring(0, 8).toUpperCase());
            wo.setSourceType("PURCHASE");
            wo.setSourceNo(po.getOrderNo());
            wo.setSourceStoreId(po.getStoreId());
            wo.setProductName("门店采购订单 " + po.getOrderNo());
            wo.setTotalQty(1);
            wo.setSettlementPeriod(po.getSettlementType());
            wo.setStatus("PENDING");

            workOrderRepo.save(wo);

            po.setWorkOrderId(wo.getId());
            po.setStatus("IN_PRODUCTION");
            purchaseOrderRepo.save(po);

            return Map.of("success", true, "workOrderNo", wo.getWorkOrderNo(), "workOrderId", wo.getId());
        } catch (Exception e) {
            return Map.of("success", false, "error", e.getMessage());
        }
    }

    // ==================== 出库发货 ====================

    @PostMapping("/{id}/ship")
    public Map<String, Object> ship(@PathVariable Long id,
                                    @RequestParam(required = false) String logisticsCompany,
                                    @RequestParam(required = false) String trackingNo) {
        Long factoryId = MerchantSessionUtils.currentFactoryId();
        try {
            PurchaseOrder po = purchaseOrderRepo.findById(id)
                    .orElseThrow(() -> new RuntimeException("采购单不存在"));
            if (!"IN_PRODUCTION".equals(po.getStatus()) && !"READY_SHIP".equals(po.getStatus())) {
                return Map.of("success", false, "error", "当前状态不允许发货:" + po.getStatus());
            }

            List<Map<String, Object>> items = objectMapper.readValue(
                po.getItems(), new TypeReference<List<Map<String, Object>>>() {});

            for (Map<String, Object> item : items) {
                String skuType = (String) item.get("skuType");
                Long skuId = Long.parseLong(item.getOrDefault("skuId", "0").toString());
                String skuName = (String) item.getOrDefault("skuName", "");
                int qty = Integer.parseInt(item.getOrDefault("qty", "0").toString());

                StockOutLog log = new StockOutLog();
                log.setStoreId(po.getStoreId());
                log.setSkuType(skuType);
                log.setSkuId(skuId);
                log.setSkuName(skuName);
                log.setQty(qty);
                log.setReason("PURCHASE");
                log.setOperator("merchant");
                log.setPurchaseOrderId(po.getId());
                // 工单关联写在 reason 末尾,避免污染 orderId 字段(配镜单语义)
                if (po.getWorkOrderId() != null) {
                    log.setReason("PURCHASE [WO#" + po.getWorkOrderId() + "]");
                }
                stockOutLogRepo.save(log);
            }

            if (po.getWorkOrderId() != null) {
                MerchantWorkOrder wo = workOrderRepo.findById(po.getWorkOrderId()).orElse(null);
                if (wo != null) {
                    wo.setStatus("COMPLETED");
                    wo.setCompletedDate(LocalDate.now());
                    workOrderRepo.save(wo);
                }
            }

            po.setStatus("SHIPPED");
            po.setShippedAt(LocalDateTime.now());
            // 物流信息落库(2026-08-04 PROC-10)
            if (logisticsCompany != null && !logisticsCompany.isBlank()) {
                po.setLogisticsCompany(logisticsCompany);
            }
            if (trackingNo != null && !trackingNo.isBlank()) {
                po.setTrackingNo(trackingNo);
            }
            purchaseOrderRepo.save(po);

            return Map.of("success", true, "status", po.getStatus(),
                "logisticsCompany", po.getLogisticsCompany(),
                "trackingNo", po.getTrackingNo());
        } catch (Exception e) {
            return Map.of("success", false, "error", e.getMessage());
        }
    }

    // ==================== 付款管理 ====================

    @PostMapping("/{id}/payment")
    public Map<String, Object> updatePayment(@PathVariable Long id,
                                              @RequestParam String settlementType,
                                              @RequestParam String paymentStatus,
                                              @RequestParam(required = false) BigDecimal paymentAmount,
                                              @RequestParam(required = false) String method) {
        Long factoryId = MerchantSessionUtils.currentFactoryId();
        try {
            PurchaseOrder po = purchaseOrderRepo.findById(id)
                    .orElseThrow(() -> new RuntimeException("采购单不存在"));

            po.setSettlementType(settlementType);

            // 本次支付金额: 付清则补齐到总金额; 否则取入参(为空按剩余应付计,避免写零流水)
            BigDecimal total = po.getTotalAmount() != null ? po.getTotalAmount() : BigDecimal.ZERO;
            BigDecimal prev = po.getPaymentAmount() != null ? po.getPaymentAmount() : BigDecimal.ZERO;
            BigDecimal thisPay;
            BigDecimal cumulative;
            if ("FULL".equals(paymentStatus)) {
                thisPay = total.subtract(prev);
                cumulative = total;
            } else {
                thisPay = paymentAmount != null ? paymentAmount : total.subtract(prev);
                cumulative = prev.add(thisPay);
            }
            po.setPaymentAmount(cumulative);

            if (cumulative.compareTo(total) >= 0) {
                po.setPaymentStatus("FULL");
                po.setPaidAt(LocalDateTime.now());
            } else if (cumulative.signum() > 0) {
                po.setPaymentStatus("INSTALLMENT");
            } else {
                po.setPaymentStatus("UNPAID");
            }

            purchaseOrderRepo.save(po);

            // 写付款流水(PROC-10): 仅本次实付金额>0 时登记
            if (thisPay.compareTo(BigDecimal.ZERO) > 0) {
                purchasePaymentService.record(po, thisPay, settlementType,
                        po.getPaymentStatus(), method, MerchantSessionUtils.currentUsername(), null);
            }

            return Map.of("success", true,
                "status", po.getPaymentStatus(),
                "paidAmount", po.getPaymentAmount());
        } catch (Exception e) {
            return Map.of("success", false, "error", e.getMessage());
        }
    }

    // ==================== 付款流水查询 ====================

    /** 查询某采购单的付款流水(新→旧) */
    @GetMapping("/{id}/payments")
    public Map<String, Object> payments(@PathVariable Long id) {
        Long factoryId = MerchantSessionUtils.currentFactoryId();
        try {
            PurchaseOrder po = purchaseOrderRepo.findById(id)
                    .orElseThrow(() -> new RuntimeException("采购单不存在"));
            Set<Long> storeIds = storeRepo.findByFactoryId(factoryId).stream()
                    .map(Store::getId).collect(Collectors.toSet());
            if (!storeIds.contains(po.getStoreId())) {
                return Map.of("success", false, "error", "无权访问");
            }
            return Map.of("success", true,
                    "orderId", po.getId(),
                    "paidAmount", po.getPaymentAmount(),
                    "paymentStatus", po.getPaymentStatus(),
                    "payments", purchasePaymentService.listByPurchaseOrder(id));
        } catch (Exception e) {
            return Map.of("success", false, "error", e.getMessage());
        }
    }
}