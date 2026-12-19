package com.lenscabin.merchant.controller;

import com.lenscabin.common.entity.*;
import com.lenscabin.common.repository.*;
import com.lenscabin.common.util.ListStats;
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

        List<StoreFrameInventory> allInvFull = invRepo.findByStoreIdIn(new ArrayList<>(storeIds));
        List<StoreFrameInventory> allInv = allInvFull;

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

        // 指标卡统计口径：全部门店库存（筛选之前），不随筛选条件变化
        long recordCount = allInvFull.size();
        int stockQty = allInvFull.stream().mapToInt(i -> i.getQuantity() != null ? i.getQuantity() : 0).sum();
        long lowStockCount = allInvFull.stream().filter(i -> i.getQuantity() != null && i.getQuantity() <= 5).count();

        model.addAttribute("inventories", allInv);
        model.addAttribute("stores", stores);
        model.addAttribute("storeId", storeId);
        model.addAttribute("lowStock", lowStock);
        model.addAttribute("lowStockAlerts", lowStockAlerts);
        model.addAttribute("totalByFrame", totalByFrame);
        model.addAttribute("stats", ListStats.of(
                ListStats.stat("门店数", stores.size()),
                ListStats.stat("库存记录", recordCount),
                ListStats.stat("库存总量", stockQty + " 件", "accent"),
                ListStats.stat("低库存预警", lowStockCount, "danger"),
                ListStats.stat("预警条目", lowStockAlerts.size(), "warn")
        ));
        model.addAttribute("pageTitle", "库存管理");
        return "inventory";
    }

    /**
     * 库存变更日志
     */
    @GetMapping("/inventory/logs")
    public String inventoryLogs(@RequestParam(required = false) Long storeId, Model model) {
        // 指标卡统计口径：全量库存变更日志（不受门店筛选影响）
        List<StoreInventoryLog> allLogs = storeId != null
                ? invLogRepo.findByStoreIdOrderByCreatedAtDesc(storeId)
                : invLogRepo.findAll();
        List<StoreInventoryLog> logs;
        if (storeId != null) {
            logs = allLogs;
        } else {
            logs = allLogs.stream()
                    .sorted(Comparator.comparing(StoreInventoryLog::getCreatedAt, Comparator.nullsLast(Comparator.reverseOrder())))
                    .limit(200)
                    .collect(Collectors.toList());
        }
        Long factoryId = MerchantSessionUtils.currentFactoryId();
        List<Store> stores = storeRepo.findByFactoryIdOrderByStoreNameAsc(factoryId);

        long inboundCount = allLogs.stream().filter(l -> "INBOUND".equals(l.getOperationType())).count();
        long outboundCount = allLogs.stream().filter(l -> "OUTBOUND".equals(l.getOperationType())).count();
        long damageCount = allLogs.stream().filter(l -> "DAMAGE".equals(l.getOperationType())).count();
        int changeQty = allLogs.stream().mapToInt(StoreInventoryLog::getQuantity).sum();

        model.addAttribute("logs", logs);
        model.addAttribute("stores", stores);
        model.addAttribute("storeId", storeId);
        model.addAttribute("stats", ListStats.of(
                ListStats.stat("日志总数", allLogs.size()),
                ListStats.stat("入库记录", inboundCount, "ok"),
                ListStats.stat("出库记录", outboundCount, "accent"),
                ListStats.stat("报损记录", damageCount, "danger"),
                ListStats.stat("库存净变动", (changeQty >= 0 ? "+" : "") + changeQty)
        ));
        model.addAttribute("pageTitle", "库存日志");
        return "inventory-logs";
    }
}
