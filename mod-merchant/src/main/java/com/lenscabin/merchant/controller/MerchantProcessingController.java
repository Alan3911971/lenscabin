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
        Long factoryId = MerchantSessionUtils.currentFactoryId();
        Set<Long> storeIds = factoryId != null
                ? storeRepo.findByFactoryId(factoryId).stream().map(Store::getId).collect(Collectors.toSet())
                : Collections.emptySet();
        
        List<SpectacleOrder> list = orderRepo.findAll().stream()
                .filter(o -> o.getStoreId() != null && storeIds.contains(o.getStoreId()))
                // 只显示需要加工的订单（已支付及以后的状态）
                .filter(o -> o.getStatus() != null && 
                        (o.getStatus().equals("PAID") || 
                         o.getStatus().equals("PENDING_PROCESS") || 
                         o.getStatus().equals("PROCESSING") || 
                         o.getStatus().equals("PENDING_DELIVERY")))
                .collect(Collectors.toList());

        // 按加工状态筛选
        if (processingStatus != null && !processingStatus.isEmpty()) {
            list = list.stream().filter(o -> processingStatus.equals(o.getProcessingStatus())).collect(Collectors.toList());
        }
        
        // 按订单状态筛选
        if (status != null && !status.isEmpty()) {
            list = list.stream().filter(o -> status.equals(o.getStatus())).collect(Collectors.toList());
        }
        
        // 按关键词筛选
        if (keyword != null && !keyword.isEmpty()) {
            String kw = keyword.trim().toLowerCase();
            list = list.stream().filter(o ->
                    (o.getOrderNo() != null && o.getOrderNo().toLowerCase().contains(kw)) ||
                    (o.getConsumerName() != null && o.getConsumerName().toLowerCase().contains(kw)) ||
                    (o.getConsumerPhone() != null && o.getConsumerPhone().toLowerCase().contains(kw)))
                    .collect(Collectors.toList());
        }
        
        // 按开始日期筛选
        if (startDate != null && !startDate.isEmpty()) {
            java.time.LocalDateTime s = java.time.LocalDateTime.parse(startDate + "T00:00:00");
            list = list.stream().filter(o -> o.getCreatedAt() != null && !o.getCreatedAt().isBefore(s)).collect(Collectors.toList());
        }
        
        // 按结束日期筛选
        if (endDate != null && !endDate.isEmpty()) {
            java.time.LocalDateTime e = java.time.LocalDateTime.parse(endDate + "T23:59:59");
            list = list.stream().filter(o -> o.getCreatedAt() != null && !o.getCreatedAt().isAfter(e)).collect(Collectors.toList());
        }
        
        // 按创建时间倒序排序
        list.sort((a, b) -> {
            if (a.getCreatedAt() == null && b.getCreatedAt() == null) return 0;
            if (a.getCreatedAt() == null) return 1;
            if (b.getCreatedAt() == null) return -1;
            return b.getCreatedAt().compareTo(a.getCreatedAt());
        });

        model.addAttribute("pageTitle", "加工管理");
        model.addAttribute("orders", list);
        model.addAttribute("processingStatus", processingStatus);
        model.addAttribute("status", status);
        model.addAttribute("keyword", keyword);
        model.addAttribute("startDate", startDate);
        model.addAttribute("endDate", endDate);
        
        return "merchant/processing";
    }

    /**
     * 更新加工状态
     */
    @PostMapping("/processing/update-status")
    @ResponseBody
    public Map<String, Object> updateProcessingStatus(@RequestParam Long orderId,
                                                       @RequestParam String processingStatus,
                                                       @RequestParam(required = false) String remark) {
        Map<String, Object> result = new HashMap<>();
        try {
            Optional<SpectacleOrder> orderOpt = orderRepo.findById(orderId);
            if (!orderOpt.isPresent()) {
                result.put("success", false);
                result.put("message", "订单不存在");
                return result;
            }
            
            SpectacleOrder order = orderOpt.get();
            order.setProcessingStatus(processingStatus);
            
            // 根据加工状态自动更新加工进度
            int progress = 0;
            switch (processingStatus) {
                case "PRESCRIPTION_PENDING":
                    progress = 10;
                    break;
                case "PENDING":
                    progress = 20;
                    break;
                case "PROCESSING":
                    progress = 50;
                    break;
                case "QC":
                    progress = 80;
                    break;
                case "READY":
                    progress = 100;
                    break;
                default:
                    progress = 0;
            }
            order.setProcessingProgress(progress);
            
            // 如果加工状态为待取货，自动更新订单状态为待发货
            if ("READY".equals(processingStatus)) {
                order.setStatus("PENDING_DELIVERY");
            }
            
            orderRepo.save(order);
            
            result.put("success", true);
            result.put("message", "加工状态更新成功");
            result.put("orderId", orderId);
            result.put("processingStatus", processingStatus);
            result.put("processingProgress", progress);
        } catch (Exception e) {
            result.put("success", false);
            result.put("message", "更新失败：" + e.getMessage());
        }
        return result;
    }
}
