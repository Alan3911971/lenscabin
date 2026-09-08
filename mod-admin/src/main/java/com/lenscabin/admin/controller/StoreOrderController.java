package com.lenscabin.admin.controller;

import com.lenscabin.admin.config.SessionUtils;
import com.lenscabin.common.entity.SpectacleOrder;
import com.lenscabin.common.repository.SpectacleOrderRepository;
import com.lenscabin.saas.service.OrderProcessingService;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.util.List;

/**
 * 门店后台 — 商品订单（2026-08-06 reasonix 接线孤儿模板）
 * 路径: /admin/store/orders
 * 渠道: ALL / STORE / ONLINE / PARTNER(映射 THIRD_PARTY)
 */
@Controller
@RequestMapping("/admin/store/orders")
public class StoreOrderController {

    private final SpectacleOrderRepository orderRepo;
    private final OrderProcessingService processingService;

    public StoreOrderController(SpectacleOrderRepository orderRepo,
                                OrderProcessingService processingService) {
        this.orderRepo = orderRepo;
        this.processingService = processingService;
    }

    @GetMapping({"", "/"})
    public String list(@RequestParam(required = false) String channel, Model model) {
        Long storeId = SessionUtils.currentStoreId();
        String currentChannel = (channel == null || channel.isEmpty()) ? "ALL" : channel;

        List<SpectacleOrder> orders;
        if ("ALL".equals(currentChannel)) {
            orders = orderRepo.findByStoreIdOrderByCreatedAtDesc(storeId);
        } else {
            String type = "PARTNER".equals(currentChannel) ? "THIRD_PARTY" : currentChannel;
            orders = orderRepo.findByStoreIdAndChannelTypeOrderByCreatedAtDesc(storeId, type);
        }

        model.addAttribute("orders", orders);
        model.addAttribute("channel", channel);
        model.addAttribute("currentChannel", currentChannel);
        model.addAttribute("pageTitle", "商品订单");
        return "admin/store/orders/list";
    }

    @GetMapping("/detail/{id}")
    public String detail(@PathVariable Long id, Model model) {
        Long storeId = SessionUtils.currentStoreId();
        SpectacleOrder order = orderRepo.findById(id).orElse(null);
        if (order == null || !storeId.equals(order.getStoreId())) {
            return "redirect:/admin/store/orders/";
        }
        model.addAttribute("order", order);
        model.addAttribute("pageTitle", "商品订单详情");
        return "admin/store/orders/detail";
    }

    @PostMapping("/update-status/{id}")
    public String updateStatus(@PathVariable Long id, @RequestParam String status, RedirectAttributes ra) {
        Long storeId = SessionUtils.currentStoreId();
        try {
            SpectacleOrder o = orderRepo.findById(id).orElse(null);
            if (o == null || !storeId.equals(o.getStoreId())) {
                ra.addFlashAttribute("error", "订单不存在或无权操作");
                return "redirect:/admin/store/orders/";
            }
            if ("PROCESSING".equals(status)) {
                processingService.startProcessing(id);
            } else if ("COMPLETED".equals(status)) {
                // 若仍处于加工中，先完成加工流转到待履约
                try {
                    processingService.completeProcessing(id);
                } catch (IllegalStateException ignored) {
                    // 不在 PROCESSING 状态则直接完成
                }
                processingService.completeOrder(id);
            } else {
                ra.addFlashAttribute("error", "不支持的状态变更: " + status);
                return "redirect:/admin/store/orders/detail/" + id;
            }
            ra.addFlashAttribute("success", "状态已更新");
        } catch (IllegalStateException e) {
            ra.addFlashAttribute("error", e.getMessage());
        }
        return "redirect:/admin/store/orders/detail/" + id;
    }
}
