package com.lenscabin.admin.controller;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.lenscabin.admin.config.SessionUtils;
import com.lenscabin.common.entity.*;
import com.lenscabin.common.repository.*;
import com.lenscabin.common.util.ListStats;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.*;

@Controller
@RequestMapping("/admin/store/purchase")
public class StorePurchaseController {
    private final PurchaseOrderRepository purchaseOrderRepo;
    private final StockInLogRepository stockInLogRepo;
    private final StoreInventoryRepository inventoryRepo;  // 用新实体(PH1-12)
    private final ObjectMapper objectMapper = new ObjectMapper();

    public StorePurchaseController(PurchaseOrderRepository purchaseOrderRepo,
                                   StockInLogRepository stockInLogRepo,
                                   StoreInventoryRepository inventoryRepo) {
        this.purchaseOrderRepo = purchaseOrderRepo;
        this.stockInLogRepo = stockInLogRepo;
        this.inventoryRepo = inventoryRepo;
    }

    @GetMapping
    public String list(Model model) {
        Long storeId = SessionUtils.currentStoreId();
        List<PurchaseOrder> orders = purchaseOrderRepo.findByStoreIdOrderByCreatedAtDesc(storeId);
        model.addAttribute("orders", orders);
        long pending = orders.stream().filter(o -> "PENDING".equals(o.getStatus())).count();
        long inProgress = orders.stream().filter(o -> "IN_PRODUCTION".equals(o.getStatus()) || "SHIPPED".equals(o.getStatus())).count();
        long done = orders.stream().filter(o -> "COMPLETED".equals(o.getStatus()) || "RECEIVED".equals(o.getStatus())).count();
        model.addAttribute("stats", ListStats.of(
                ListStats.stat("采购单", orders.size(), "accent"),
                ListStats.stat("待付款", pending, "warn"),
                ListStats.stat("生产运输中", inProgress, ""),
                ListStats.stat("已完成", done, "ok")
        ));
        model.addAttribute("pageTitle", "采购申请");
        return "admin/store/purchase/list";
    }

    @GetMapping("/create")
    public String createForm(Model model) {
        model.addAttribute("pageTitle", "新建采购申请");
        return "admin/store/purchase/create";
    }

    @PostMapping
    @ResponseBody
    public Map<String, Object> create(@RequestBody Map<String, Object> body) {
        Long storeId = SessionUtils.currentStoreId();
        try {
            PurchaseOrder po = new PurchaseOrder();
            po.setStoreId(storeId);
            po.setOrderNo("PO" + UUID.randomUUID().toString().substring(0, 8).toUpperCase());
            po.setSupplierName((String) body.getOrDefault("supplierName", "总部"));

            List<Map<String, Object>> items = objectMapper.convertValue(
                body.get("items"), new TypeReference<List<Map<String, Object>>>() {});
            po.setItems(objectMapper.writeValueAsString(items));

            BigDecimal total = items.stream()
                .map(i -> BigDecimal.valueOf(((Number) i.get("price")).doubleValue())
                    .multiply(BigDecimal.valueOf(((Number) i.get("qty")).intValue())))
                .reduce(BigDecimal.ZERO, BigDecimal::add);
            po.setTotalAmount(total);
            po.setStatus("PENDING");
            po.setPaymentStatus("UNPAID");
            po.setPaymentAmount(BigDecimal.ZERO);

            purchaseOrderRepo.save(po);
            return Map.of("success", true, "id", po.getId(), "orderNo", po.getOrderNo());
        } catch (Exception e) {
            return Map.of("success", false, "error", e.getMessage());
        }
    }

    @GetMapping("/{id}")
    public String detail(@PathVariable Long id, Model model) {
        Long storeId = SessionUtils.currentStoreId();
        PurchaseOrder po = purchaseOrderRepo.findById(id).orElse(null);
        if (po == null || !po.getStoreId().equals(storeId)) {
            return "redirect:/admin/store/purchase";
        }
        try {
            List<Map<String, Object>> items = objectMapper.readValue(
                po.getItems(), new TypeReference<List<Map<String, Object>>>() {});
            model.addAttribute("items", items);
        } catch (Exception e) {
            model.addAttribute("items", List.of());
        }
        model.addAttribute("order", po);
        model.addAttribute("pageTitle", "采购单 #" + po.getOrderNo());
        return "admin/store/purchase/detail";
    }

    @PostMapping("/{id}/receive")
    @ResponseBody
    public Map<String, Object> receive(@PathVariable Long id) {
        Long storeId = SessionUtils.currentStoreId();
        PurchaseOrder po = purchaseOrderRepo.findById(id).orElse(null);
        if (po == null || !po.getStoreId().equals(storeId)) {
            return Map.of("success", false, "error", "订单不存在");
        }
        if (!"SHIPPED".equals(po.getStatus())) {
            return Map.of("success", false, "error", "当前状态不可收货");
        }
        try {
            List<Map<String, Object>> items = objectMapper.readValue(
                po.getItems(), new TypeReference<List<Map<String, Object>>>() {});
            int count = 0;
            for (Map<String, Object> item : items) {
                String skuType = (String) item.get("skuType");
                Long skuId = Long.valueOf(item.get("skuId").toString());
                int qty = ((Number) item.get("qty")).intValue();
                String skuName = (String) item.getOrDefault("skuName", "");

                // 找或建库存(PH1-12 新模型)
                StoreInventory inv = inventoryRepo
                    .findByStoreIdAndSkuTypeAndSkuId(storeId, skuType, skuId)
                    .orElseGet(() -> {
                        StoreInventory nv = new StoreInventory();
                        nv.setStoreId(storeId);
                        nv.setSkuType(skuType);
                        nv.setSkuId(skuId);
                        nv.setSkuName(skuName);
                        nv.setQuantity(0);
                        return nv;
                    });
                inv.setQuantity(inv.getQuantity() + qty);
                inventoryRepo.save(inv);

                // 入库日志(字段对齐 StockInLog 实际定义)
                StockInLog log = new StockInLog();
                log.setStoreId(storeId);
                log.setSkuType(skuType);
                log.setSkuId(skuId);
                log.setSkuName(skuName);
                log.setQty(qty);
                log.setPurchaseOrderId(po.getId());
                log.setOperator("store");
                stockInLogRepo.save(log);
                count++;
            }
            po.setStatus("RECEIVED");
            po.setReceivedAt(LocalDateTime.now());
            purchaseOrderRepo.save(po);
            return Map.of("success", true, "inboundCount", count);
        } catch (Exception e) {
            return Map.of("success", false, "error", e.getMessage());
        }
    }
}
