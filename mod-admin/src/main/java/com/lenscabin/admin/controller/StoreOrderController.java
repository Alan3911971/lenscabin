package com.lenscabin.admin.controller;

import com.lenscabin.admin.config.SessionUtils;
import com.lenscabin.common.entity.SpectacleOrder;
import com.lenscabin.common.repository.SpectacleOrderRepository;
import com.lenscabin.saas.service.OrderProcessingService;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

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

    /** 订单列表的状态分组：已支付待处理 = PROCESS + DELIVER */
    static final Map<String, List<String>> STATUS_GROUPS = Map.of(
            "UNPAID", List.of("PENDING"),
            "PROCESS", List.of("PAID", "PENDING_PROCESS", "PROCESSING"),
            "DELIVER", List.of("PENDING_DELIVERY", "SHIPPED", "ARRIVED"),
            "DONE", List.of("PICKED_UP", "COMPLETED"),
            "CLOSED", List.of("CANCELLED", "REFUNDING", "REFUNDED"));

    @GetMapping({"", "/"})
    public String list(@RequestParam(required = false) String channel,
                       @RequestParam(required = false) String status,
                       @RequestParam(required = false) String keyword,
                       Model model) {
        Long storeId = SessionUtils.currentStoreIdOrDefault();
        String currentChannel = (channel == null || channel.isEmpty()) ? "ALL" : channel;
        String currentStatus = (status == null || !STATUS_GROUPS.containsKey(status)) ? "ALL" : status;
        String kw = (keyword == null || keyword.isBlank()) ? null : keyword.trim();

        List<SpectacleOrder> channelOrders;
        if ("ALL".equals(currentChannel)) {
            channelOrders = orderRepo.findByStoreIdOrderByCreatedAtDesc(storeId);
        } else {
            String type = "PARTNER".equals(currentChannel) ? "THIRD_PARTY" : currentChannel;
            channelOrders = orderRepo.findByStoreIdAndChannelTypeOrderByCreatedAtDesc(storeId, type);
        }

        List<SpectacleOrder> orders = channelOrders.stream()
                .filter(o -> "ALL".equals(currentStatus) || STATUS_GROUPS.get(currentStatus).contains(nz(o.getStatus())))
                .filter(o -> kw == null || matches(o, kw))
                .toList();

        // 指标：按当前渠道的全部订单统计（不受状态筛选和关键字影响）
        long paidCount = channelOrders.stream().filter(o -> inGroup(o, "PROCESS") || inGroup(o, "DELIVER") || inGroup(o, "DONE")).count();
        BigDecimal paidAmount = channelOrders.stream()
                .filter(o -> inGroup(o, "PROCESS") || inGroup(o, "DELIVER") || inGroup(o, "DONE"))
                .map(StoreOrderController::payAmount).reduce(BigDecimal.ZERO, BigDecimal::add);

        model.addAttribute("orders", orders);
        model.addAttribute("channel", channel);
        model.addAttribute("currentChannel", currentChannel);
        model.addAttribute("currentStatus", currentStatus);
        model.addAttribute("keyword", kw);
        model.addAttribute("countAll", channelOrders.size());
        model.addAttribute("countUnpaid", channelOrders.stream().filter(o -> inGroup(o, "UNPAID")).count());
        model.addAttribute("countProcess", channelOrders.stream().filter(o -> inGroup(o, "PROCESS")).count());
        model.addAttribute("countDeliver", channelOrders.stream().filter(o -> inGroup(o, "DELIVER")).count());
        model.addAttribute("countDone", channelOrders.stream().filter(o -> inGroup(o, "DONE")).count());
        model.addAttribute("countClosed", channelOrders.stream().filter(o -> inGroup(o, "CLOSED")).count());
        model.addAttribute("paidAmount", paidAmount);
        model.addAttribute("paidCount", paidCount);
        model.addAttribute("pageTitle", "商品订单");
        return "admin/store/orders/list";
    }

    static boolean inGroup(SpectacleOrder o, String group) {
        return STATUS_GROUPS.get(group).contains(nz(o.getStatus()));
    }

    /** 实付优先，未记录实付时取订单金额 */
    static BigDecimal payAmount(SpectacleOrder o) {
        BigDecimal v = o.getActualPayAmount() != null ? o.getActualPayAmount() : o.getTotalAmount();
        return v != null ? v : BigDecimal.ZERO;
    }

    /** 关键字匹配订单号、顾客姓名、顾客电话、镜架、镜片 */
    private static boolean matches(SpectacleOrder o, String kw) {
        String k = kw.toLowerCase();
        return contains(o.getOrderNo(), k) || contains(o.getConsumerName(), k) || contains(o.getConsumerPhone(), k)
                || contains(o.getFrameName(), k) || contains(o.getLensName(), k);
    }

    private static boolean contains(String s, String kw) {
        return s != null && s.toLowerCase().contains(kw);
    }

    private static String nz(String s) {
        return s == null ? "" : s;
    }

    @GetMapping("/detail/{id}")
    public String detail(@PathVariable Long id, Model model) {
        Long storeId = SessionUtils.currentStoreIdOrDefault();
        SpectacleOrder order = orderRepo.findById(id).orElse(null);
        if (order == null || !storeId.equals(order.getStoreId())) {
            return "redirect:/admin/store/orders/";
        }
        model.addAttribute("order", order);
        model.addAttribute("payAmount", payAmount(order));
        model.addAttribute("pageTitle", "商品订单详情");
        return "admin/store/orders/detail";
    }

    @PostMapping("/update-status/{id}")
    public String updateStatus(@PathVariable Long id, @RequestParam String status, RedirectAttributes ra) {
        Long storeId = SessionUtils.currentStoreIdOrDefault();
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
