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

/**
 * 商家后台 — 加工管理
 */
@Controller
@RequestMapping("/merchant")
public class MerchantProcessingController {

    private final SpectacleOrderRepository orderRepo;
    private final StoreRepository storeRepo;

    public MerchantProcessingController(SpectacleOrderRepository orderRepo,
                                        StoreRepository storeRepo) {
        this.orderRepo = orderRepo;
        this.storeRepo = storeRepo;
    }

    /**
     * 加工订单列表
     */
    @GetMapping("/processing")
    public String processing(@RequestParam(required = false) String processingStatus,
                            @RequestParam(required = false) String status,
                            @RequestParam(required = false) String keyword,
                            @RequestParam(required = false) String startDate,
                            @RequestParam(required = false) String endDate,
                            Model model) {
        // 先返回空列表，测试页面是否可以正常渲染
        List<SpectacleOrder> list = new ArrayList<>();
        
        model.addAttribute("pageTitle", "加工管理");
        model.addAttribute("orders", list);
        model.addAttribute("processingStatus", processingStatus);
        model.addAttribute("status", status);
        model.addAttribute("keyword", keyword);
        model.addAttribute("startDate", startDate);
        model.addAttribute("endDate", endDate);
        
        return "merchant/processing";
    }
}
