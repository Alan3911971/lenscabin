package com.lenscabin.admin.controller;

import com.lenscabin.admin.config.SessionUtils;
import com.lenscabin.saas.service.StoreStockService;
import org.springframework.web.bind.annotation.*;

import java.util.*;

/**
 * 门店库存 REST API (PH1-12)
 * 路径: /admin/store/inventory/api/*
 * 供前端 inventory.html 调用
 */
@RestController
@RequestMapping("/admin/store/inventory/api")
public class StoreInventoryApiController {

    private final StoreStockService stockService;

    public StoreInventoryApiController(StoreStockService stockService) {
        this.stockService = stockService;
    }

    private Long currentStoreId() {
        Long storeId = SessionUtils.currentStoreId();
        return storeId != null ? storeId : 1L;
    }

    /** 入库 */
    @PostMapping("/in")
    public Map<String, Object> stockIn(@RequestBody Map<String, Object> body) {
        Long storeId = currentStoreId();
        Long frameId = body.get("frameId") != null ? ((Number) body.get("frameId")).longValue() : null;
        Long lensId = body.get("lensId") != null ? ((Number) body.get("lensId")).longValue() : null;
        int qty = body.get("qty") != null ? ((Number) body.get("qty")).intValue() : 1;
        String supplier = (String) body.getOrDefault("supplier", "");
        String batchNo = (String) body.getOrDefault("batchNo", "");
        String location = (String) body.getOrDefault("location", "");
        String operator = SessionUtils.currentUser() != null ? SessionUtils.currentUser().getRealName() : "system";

        try {
            stockService.stockIn(storeId, frameId, lensId, qty, supplier, batchNo, location, operator);
            return Map.of("success", true, "message", "入库成功");
        } catch (Exception e) {
            return Map.of("success", false, "message", e.getMessage());
        }
    }

    /** 出库 */
    @PostMapping("/out")
    public Map<String, Object> stockOut(@RequestBody Map<String, Object> body) {
        Long storeId = currentStoreId();
        Long frameId = body.get("frameId") != null ? ((Number) body.get("frameId")).longValue() : null;
        Long lensId = body.get("lensId") != null ? ((Number) body.get("lensId")).longValue() : null;
        int qty = body.get("qty") != null ? ((Number) body.get("qty")).intValue() : 1;
        Long orderId = body.get("orderId") != null ? ((Number) body.get("orderId")).longValue() : null;
        String reason = (String) body.getOrDefault("reason", "");
        String operator = SessionUtils.currentUser() != null ? SessionUtils.currentUser().getRealName() : "system";

        try {
            stockService.stockOut(storeId, frameId, lensId, qty, orderId, reason, operator);
            return Map.of("success", true, "message", "出库成功");
        } catch (Exception e) {
            return Map.of("success", false, "message", e.getMessage());
        }
    }

    /** 盘点清单 */
    @GetMapping("/check")
    public Map<String, Object> checkList() {
        Long storeId = currentStoreId();
        List<Map<String, Object>> items = stockService.checkList(storeId);
        return Map.of("success", true, "data", items);
    }

    /** 低库存预警 */
    @GetMapping("/alerts")
    public Map<String, Object> alerts(@RequestParam(defaultValue = "3") int threshold) {
        Long storeId = currentStoreId();
        List<Map<String, Object>> items = stockService.lowStockAlerts(storeId, threshold);
        return Map.of("success", true, "data", items);
    }
}
