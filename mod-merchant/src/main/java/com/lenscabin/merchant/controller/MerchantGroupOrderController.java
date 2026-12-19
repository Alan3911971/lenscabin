package com.lenscabin.merchant.controller;

import com.lenscabin.common.entity.SpectacleOrder;
import com.lenscabin.common.entity.Store;
import com.lenscabin.common.repository.SpectacleOrderRepository;
import com.lenscabin.common.repository.StoreRepository;
import com.lenscabin.common.util.ListStats;
import com.lenscabin.merchant.config.MerchantSessionUtils;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.util.*;
import java.util.stream.Collectors;

/** 商家后台 — 拼团订单 */
@Controller
@RequestMapping("/merchant")
public class MerchantGroupOrderController {

    private final SpectacleOrderRepository orderRepo;
    private final StoreRepository storeRepo;

    public MerchantGroupOrderController(SpectacleOrderRepository orderRepo, StoreRepository storeRepo) {
        this.orderRepo = orderRepo;
        this.storeRepo = storeRepo;
    }

    // @GetMapping("/group-buy") -- removed: conflicts with MerchantOrderController, which already handles /merchant/group-buy
    public String list(@RequestParam(required = false) String activityType,
                       @RequestParam(required = false) String status,
                       @RequestParam(required = false) String customLens,
                       @RequestParam(required = false) String keyword,
                       Model model) {
        Long factoryId = MerchantSessionUtils.currentFactoryId();
        Set<Long> storeIds = factoryId != null
                ? storeRepo.findByFactoryId(factoryId).stream().map(Store::getId).collect(Collectors.toSet())
                : Collections.emptySet();
        List<SpectacleOrder> list = orderRepo.findAll().stream()
                .filter(o -> "GROUP_BUY".equals(o.getOrderType()))
                .collect(Collectors.toList());
        // 指标卡统计口径（2026-12-17 列表页标准块）：全量拼团订单，不带筛选、不受分页影响。
        // 与 MerchantGroupBuyController 共用 group-buy 视图，两边都注入，保证无论走哪个入口都有指标卡。
        long totalCount = list.size();
        long pendingCount = list.stream().filter(o -> "PENDING".equals(o.getGroupStatus())).count();
        long successCount = list.stream().filter(o -> "SUCCESS".equals(o.getGroupStatus())).count();
        long failedCount = list.stream().filter(o -> "FAILED".equals(o.getGroupStatus())).count();
        BigDecimal salesAmount = list.stream()
                .map(SpectacleOrder::getActualPayAmount).filter(Objects::nonNull)
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        model.addAttribute("orders", list);
        model.addAttribute("stats", ListStats.of(
                ListStats.stat("拼团订单", totalCount),
                ListStats.stat("拼团中", pendingCount, "warn"),
                ListStats.stat("已成团", successCount, "ok"),
                ListStats.stat("成团失败", failedCount, "danger"),
                ListStats.stat("成交总额", "¥" + salesAmount, "accent")
        ));
        model.addAttribute("pageTitle", "拼团订单");
        return "group-buy";
    }
}
