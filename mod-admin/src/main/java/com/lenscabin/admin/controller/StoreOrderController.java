package com.lenscabin.admin.controller;

import com.lenscabin.admin.config.SessionUtils;
import com.lenscabin.common.entity.PaymentRecord;
import com.lenscabin.common.entity.SpectacleOrder;
import com.lenscabin.common.repository.PaymentRecordRepository;
import com.lenscabin.common.repository.SpectacleOrderRepository;
import com.lenscabin.saas.service.OrderProcessingService;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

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
    private final PaymentRecordRepository paymentRepo;

    public StoreOrderController(SpectacleOrderRepository orderRepo,
                                OrderProcessingService processingService,
                                PaymentRecordRepository paymentRepo) {
        this.orderRepo = orderRepo;
        this.processingService = processingService;
        this.paymentRepo = paymentRepo;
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
        /* 2026-12-17：付款方式 / 支付时间补全。
           订单主表 lc_spectacle_order.paymentMethod / payTime 大量为 NULL（历史数据如此），
           真实支付渠道与时间只在 lc_payment_record（platform / paidAt）。
           这里一次 IN 查回当前列表所有订单的支付流水，取每单最新一笔 PAID 流水的
           platform + paidAt 做展示层映射，不回写订单表、不动历史数据。
           口径与商家后台 /merchant/orders 完全一致。 */
        Map<Long, String> paymentLabelMap = new HashMap<>();
        Map<Long, String> paymentClassMap = new HashMap<>();
        Map<Long, String> paymentTimeMap = new HashMap<>();
        java.time.format.DateTimeFormatter payFmt = java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");
        List<Long> orderIds = orders.stream().map(SpectacleOrder::getId).toList();
        Map<Long, List<PaymentRecord>> paymentsByOrder = orderIds.isEmpty()
                ? Collections.emptyMap()
                : paymentRepo.findByOrderIdInOrderByCreatedAtDesc(orderIds).stream()
                        .collect(Collectors.groupingBy(PaymentRecord::getOrderId));
        for (SpectacleOrder o : orders) {
            List<PaymentRecord> payments = paymentsByOrder.getOrDefault(o.getId(), List.of());
            // payments 已按 createdAt DESC 排序，findFirst 即最新一笔成功支付
            PaymentRecord latestPaid = payments.stream()
                    .filter(p -> "PAID".equals(p.getStatus()))
                    .findFirst().orElse(null);
            if (latestPaid == null) continue;
            String platform = latestPaid.getPlatform();
            if (platform != null && !platform.isEmpty()) {
                String p = platform.toLowerCase();
                String label, css;
                if ("wechat".equals(p)) { label = "微信支付"; css = "pay-wechat"; }
                else if ("alipay".equals(p)) { label = "支付宝"; css = "pay-alipay"; }
                else if ("cash".equals(p)) { label = "现金"; css = "pay-cash"; }
                else if ("card".equals(p)) { label = "银行卡"; css = "pay-card"; }
                else { label = platform; css = "pay-other"; }
                paymentLabelMap.put(o.getId(), label);
                paymentClassMap.put(o.getId(), css);
            }
            java.time.LocalDateTime payAt = latestPaid.getPaidAt() != null
                    ? latestPaid.getPaidAt() : latestPaid.getCreatedAt();
            if (payAt != null) paymentTimeMap.put(o.getId(), payAt.format(payFmt));
        }
        model.addAttribute("paymentLabelMap", paymentLabelMap);
        model.addAttribute("paymentClassMap", paymentClassMap);
        model.addAttribute("paymentTimeMap", paymentTimeMap);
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
        /* 2026-12-17：详情页同样补付款方式 / 支付时间（口径同列表页、商家后台）。 */
        List<PaymentRecord> orderPayments = paymentRepo.findByOrderIdOrderByCreatedAtDesc(id);
        model.addAttribute("orderPayments", orderPayments);
        PaymentRecord latestPaid = orderPayments.stream()
                .filter(p -> "PAID".equals(p.getStatus()))
                .findFirst().orElse(null);
        String payLabel = null, payClass = null, payTime = null;
        if (latestPaid != null) {
            String platform = latestPaid.getPlatform();
            if (platform != null && !platform.isEmpty()) {
                String p = platform.toLowerCase();
                if ("wechat".equals(p)) { payLabel = "微信支付"; payClass = "pay-wechat"; }
                else if ("alipay".equals(p)) { payLabel = "支付宝"; payClass = "pay-alipay"; }
                else if ("cash".equals(p)) { payLabel = "现金"; payClass = "pay-cash"; }
                else if ("card".equals(p)) { payLabel = "银行卡"; payClass = "pay-card"; }
                else { payLabel = platform; payClass = "pay-other"; }
            }
            java.time.LocalDateTime payAt = latestPaid.getPaidAt() != null
                    ? latestPaid.getPaidAt() : latestPaid.getCreatedAt();
            if (payAt != null) payTime = payAt.format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"));
        }
        model.addAttribute("payLabel", payLabel);
        model.addAttribute("payClass", payClass);
        model.addAttribute("payTime", payTime);
        /* 收款明细卡的合计行：真实求和，不写死数值。 */
        BigDecimal paidTotal = BigDecimal.ZERO;
        BigDecimal refundTotal = BigDecimal.ZERO;
        for (PaymentRecord p : orderPayments) {
            if (p.getAmount() == null) continue;
            if ("PAID".equals(p.getStatus())) paidTotal = paidTotal.add(p.getAmount());
            if ("REFUNDED".equals(p.getStatus())) refundTotal = refundTotal.add(p.getAmount());
        }
        model.addAttribute("paidTotal", paidTotal);
        model.addAttribute("refundTotal", refundTotal);
        model.addAttribute("netPaid", paidTotal.subtract(refundTotal));
        model.addAttribute("pageTitle", "商品订单详情");
        return "admin/store/orders/detail";
    }

    /**
     * 订单收款明细（2026-12-17 新增，与商家后台 /merchant/charges/order-payments 同口径）。
     * GET /admin/store/orders/payments/{id}
     *
     * <p>必须校验订单归属本门店，否则可拿别店订单号查收款/退款明细。
     */
    @GetMapping("/payments/{id}")
    @ResponseBody
    public Map<String, Object> orderPayments(@PathVariable Long id) {
        Map<String, Object> result = new HashMap<>();
        Long storeId = SessionUtils.currentStoreIdOrDefault();
        SpectacleOrder target = orderRepo.findById(id).orElse(null);
        if (target == null || !storeId.equals(target.getStoreId())) {
            result.put("success", false);
            result.put("message", "无权查看该订单");
            return result;
        }
        List<PaymentRecord> payments = paymentRepo.findByOrderIdOrderByCreatedAtDesc(id);
        BigDecimal totalPaid = BigDecimal.ZERO;
        BigDecimal totalRefund = BigDecimal.ZERO;
        for (PaymentRecord p : payments) {
            if (p.getAmount() == null) continue;
            if ("PAID".equals(p.getStatus())) totalPaid = totalPaid.add(p.getAmount());
            if ("REFUNDED".equals(p.getStatus())) totalRefund = totalRefund.add(p.getAmount());
        }
        result.put("success", true);
        result.put("payments", payments);
        result.put("totalPaid", totalPaid);
        result.put("totalRefund", totalRefund);
        result.put("netPaid", totalPaid.subtract(totalRefund));
        return result;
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
