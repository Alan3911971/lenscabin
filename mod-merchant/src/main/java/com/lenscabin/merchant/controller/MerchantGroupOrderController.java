package com.lenscabin.merchant.controller;

import com.lenscabin.common.entity.SpectacleOrder;
import com.lenscabin.common.entity.Store;
import com.lenscabin.common.repository.SpectacleOrderRepository;
import com.lenscabin.common.repository.StoreRepository;
import com.lenscabin.merchant.config.MerchantSessionUtils;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;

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
        model.addAttribute("orders", list);
        model.addAttribute("pageTitle", "拼团订单");
        return "group-buy";
    }
}
