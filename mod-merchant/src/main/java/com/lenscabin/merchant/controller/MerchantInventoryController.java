package com.lenscabin.merchant.controller;

import com.lenscabin.common.entity.*;
import com.lenscabin.common.repository.*;
import com.lenscabin.merchant.config.MerchantSessionUtils;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;

import java.util.*;
import java.util.stream.Collectors;

/**
 * 商家后台 — 库存管理（2026-10-21 从 MerchantStoreController 拆分，P1 第 2 期）
 *
 * <p>原 1487 行巨类按职责域拆分，本类承接「库存」域：库存看板、库存变更日志。
 * 类级映射 /merchant 与原巨类一致，方法路径 /inventory、/inventory/logs 保持不变，用户无感知。
 */
@Controller
@RequestMapping("/merchant")
public class MerchantInventoryController {

    private final StoreRepository storeRepo;
    private final StoreFrameInventoryRepository invRepo;
    private final StoreInventoryLogRepository invLogRepo;

    public MerchantInventoryController(StoreRepository storeRepo,
                                       StoreFrameInventoryRepository invRepo,
                                       StoreInventoryLogRepository invLogRepo) {
        this.storeRepo = storeRepo;
        this.invRepo = invRepo;
        this.invLogRepo = invLogRepo;
    }

    @GetMapping("/inventory")
    public String inventory(@RequestParam(required = false) Long storeId,
                            @RequestParam(defaultValue = "0") int lowStock,
                            Model model) {
        Long factoryId = MerchantSessionUtils.currentFactoryId();
        List<Store> stores = storeRepo.findByFactoryIdOrderByStoreNameAsc(factoryId);
        Set<Long> storeIds = stores.stream().map(Store::getId).collect(Collectors.toSet());

        List<StoreFrameInventory> allInv = invRepo.findByStoreIdIn(new ArrayList<>(storeIds));

        // 按门店过滤
        if (storeId != null) {
            Long sid = storeId;
            allInv = allInv.stream().filter(i -> sid.equals(i.getStoreId())).collect(Collectors.toList());
        }

        // 低库存过滤
        if (lowStock > 0) {
            int threshold = lowStock;
            allInv = allInv.stream().filter(i -> i.getQuantity() <= threshold).collect(Collectors.toList());
        }

        // 汇总低库存预警
        List<Map<String, Object>> lowStockAlerts = new ArrayList<>();
        for (Store s : stores) {
            for (StoreFrameInventory inv : invRepo.findByStoreId(s.getId())) {
                if (inv.getQuantity() <= 5) {
                    Map<String, Object> alert = new LinkedHashMap<>();
                    alert.put("storeName", s.getStoreName());
                    alert.put("frameName", inv.getFrameName());
                    alert.put("quantity", inv.getQuantity());
                    lowStockAlerts.add(alert);
                }
            }
        }

        // 按镜架汇总全部门店库存
        Map<String, Integer> totalByFrame = new LinkedHashMap<>();
        for (StoreFrameInventory inv : allInv) {
            String name = inv.getFrameName() != null ? inv.getFrameName() : "镜架#" + inv.getFrameId();
            totalByFrame.merge(name, inv.getQuantity(), Integer::sum);
        }

        model.addAttribute("inventories", allInv);
        model.addAttribute("stores", stores);
        model.addAttribute("storeId", storeId);
        model.addAttribute("lowStock", lowStock);
        model.addAttribute("lowStockAlerts", lowStockAlerts);
        model.addAttribute("totalByFrame", totalByFrame);
        model.addAttribute("pageTitle", "库存管理");
        return "inventory";
    }

    /**
     * 库存变更日志
     */
    @GetMapping("/inventory/logs")
    public String inventoryLogs(@RequestParam(required = false) Long storeId, Model model) {
        List<StoreInventoryLog> logs;
        if (storeId != null) {
            logs = invLogRepo.findByStoreIdOrderByCreatedAtDesc(storeId);
        } else {
            logs = invLogRepo.findAll().stream()
                    .sorted(Comparator.comparing(StoreInventoryLog::getCreatedAt, Comparator.nullsLast(Comparator.reverseOrder())))
                    .limit(200)
                    .collect(Collectors.toList());
        }
        Long factoryId = MerchantSessionUtils.currentFactoryId();
        List<Store> stores = storeRepo.findByFactoryIdOrderByStoreNameAsc(factoryId);
        model.addAttribute("logs", logs);
        model.addAttribute("stores", stores);
        model.addAttribute("storeId", storeId);
        model.addAttribute("pageTitle", "库存日志");
        return "inventory-logs";
    }
}
