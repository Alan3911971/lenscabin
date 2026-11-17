package com.lenscabin.merchant.controller;

import com.lenscabin.common.entity.*;
import com.lenscabin.common.repository.*;
import com.lenscabin.merchant.config.MerchantSessionUtils;
import com.lenscabin.merchant.service.OrderSyncService;
import com.lenscabin.common.util.MemberNames;
import com.lenscabin.common.audit.AuditLogger;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.*;

/**
 * 商家后台 — 会员订单收费（2026-10-21 从 MerchantStoreController 拆分，P1 第 4 期）
 *
 * <p>原 1487 行巨类按职责域拆分，本类承接「会员订单收费」域：
 * 会员开单（表单 + AJAX）、订单收款、设置配送方式。类级映射 /merchant 与原巨类一致，
 * 方法路径 /stores/{id}/members/{memberId}/order*、/stores/{id}/orders/{orderId}/collect|deliver 保持不变。
 */
@Controller
@RequestMapping("/merchant")
public class MerchantMemberOrderController {

    private final StoreStaffRepository staffRepository;
    private final SpectacleOrderRepository orderRepo;
    private final StoreMemberRepository memberRepo;
    private final PaymentRecordRepository paymentRepo;
    private final OrderSyncService orderSyncService;
    // 2026-11-17（LC-SHARE-FIRSTBUY-1117）：好友首次购买 → 分享人得 ¥30 券
    private final com.lenscabin.saas.service.SharePurchaseRewardTrigger sharePurchaseRewardTrigger;

    public MerchantMemberOrderController(StoreStaffRepository staffRepository,
                                         SpectacleOrderRepository orderRepo,
                                         StoreMemberRepository memberRepo,
                                         PaymentRecordRepository paymentRepo,
                                         OrderSyncService orderSyncService,
                                         com.lenscabin.saas.service.SharePurchaseRewardTrigger sharePurchaseRewardTrigger) {
        this.staffRepository = staffRepository;
        this.orderRepo = orderRepo;
        this.memberRepo = memberRepo;
        this.paymentRepo = paymentRepo;
        this.orderSyncService = orderSyncService;
        this.sharePurchaseRewardTrigger = sharePurchaseRewardTrigger;
    }

    /**
     * 会员开单: 写 lc_spectacle_order, status=PENDING_PROCESS, pickupCode=6位随机
     */
    @PostMapping("/stores/{id}/members/{memberId}/order")
    public String createMemberOrder(@PathVariable Long id,
                                    @PathVariable Long memberId,
                                    @RequestParam(required = false) Long frameId,
                                    @RequestParam(required = false) String frameName,
                                    @RequestParam(required = false) BigDecimal framePrice,
                                    @RequestParam(required = false) Long lensId,
                                    @RequestParam(required = false) String lensName,
                                    @RequestParam(required = false) BigDecimal lensPrice,
                                    @RequestParam(required = false) BigDecimal processingFee,
                                    @RequestParam(required = false) String paymentMethod,
                                    @RequestParam(required = false) String processMode,
                                    @RequestParam(required = false) String deliveryMode,
                                    @RequestParam(required = false) String expressCompany,
                                    @RequestParam(required = false) String expressNo,
                                    @RequestParam(required = false) String receiverName,
                                    @RequestParam(required = false) String receiverPhone,
                                    @RequestParam(required = false) String receiverAddress,
                                    @RequestParam(required = false) String urgent,
                                    @RequestParam(required = false) String notes,
                                    RedirectAttributes ra) {
        String role = MerchantSessionUtils.currentRole();
        Long sessionStoreId = MerchantSessionUtils.currentStoreId();
        if (!"FACTORY_ADMIN".equals(role) && (sessionStoreId == null || !sessionStoreId.equals(id))) {
            return sessionStoreId != null ? "redirect:/merchant/stores/" + sessionStoreId + "/customers" : "redirect:/merchant/board/fullscreen";
        }
        StoreMember member = memberRepo.findById(memberId).orElse(null);
        if (member == null || !member.getStoreId().equals(id)) {
            ra.addFlashAttribute("error", "会员不存在或不属于该门店");
            return "redirect:/merchant/stores/" + id + "/customers";
        }
        SpectacleOrder order = new SpectacleOrder();
        order.setOrderNo(generateOrderNo());
        order.setStoreId(id);
        order.setMemberId(member.getId());
        order.setConsumerName(MemberNames.of(member));   // MEMBER-NAME-002：订单快照用显示名，避免空名
        order.setConsumerPhone(member.getPhone());
        order.setFrameId(frameId);
        order.setFrameName(frameName);
        order.setFramePrice(framePrice);
        order.setLensId(lensId);
        order.setLensName(lensName);
        order.setLensPrice(lensPrice);
        order.setProcessingFee(processingFee);
        BigDecimal total = BigDecimal.ZERO;
        if (framePrice != null) total = total.add(framePrice);
        if (lensPrice != null) total = total.add(lensPrice);
        if (processingFee != null) total = total.add(processingFee);
        order.setTotalAmount(total);
        order.setPaymentMethod(paymentMethod);
        order.setProcessMode(processMode);
        order.setDeliveryMode(deliveryMode);
        order.setExpressCompany(expressCompany);
        order.setExpressNo(expressNo);
        order.setReceiverName(receiverName);
        order.setReceiverPhone(receiverPhone);
        order.setReceiverAddress(receiverAddress);
        order.setUrgent("URGENT".equals(urgent) ? "URGENT" : "NORMAL");
        order.setNotes(notes);
        order.setStatus("PENDING_PROCESS");
        order.setOrderSource("WALK_IN");
        order.setPickupCode(String.format("%06d", new Random().nextInt(1000000)));
        // 开单店员
        Long staffId = MerchantSessionUtils.currentUserId();
        order.setStaffId(staffId);
        String staffName = MerchantSessionUtils.currentUsername();
        if (staffId != null) {
            staffRepository.findById(staffId).ifPresent(s -> {
                order.setStaffName(s.getRealName() != null && !s.getRealName().isEmpty() ? s.getRealName() : s.getUsername());
            });
        }
        if (order.getStaffName() == null) order.setStaffName(staffName);
        order.setSubmittedAt(LocalDateTime.now());
        orderRepo.save(order);
        // 同步到前台订单表（线下订单）
        orderSyncService.syncToSiteOrder(order, null);
        // 更新会员最后到店时间
        member.setLastVisitAt(LocalDateTime.now());
        memberRepo.save(member);
        AuditLogger.audit(AuditLogger.Module.MERCHANT, "member.order", order.getId(), MerchantSessionUtils.currentUsername(),
                AuditLogger.Result.SUCCESS, null, "spectacle_order", order.getOrderNo(), null, null);
        ra.addFlashAttribute("success", "开单成功，单号 " + order.getOrderNo() + "（取镜码 " + order.getPickupCode() + "）");
        return "redirect:/merchant/orders";
    }

    // ===== AJAX 开单 + 收款流程 =====

    @PostMapping("/stores/{id}/members/{memberId}/order-ajax")
    @org.springframework.web.bind.annotation.ResponseBody
    public Map<String, Object> createMemberOrderAjax(@PathVariable Long id,
                                    @PathVariable Long memberId,
                                    @RequestParam(required = false) String itemsJson,
                                    @RequestParam(required = false) BigDecimal processingFee,
                                    @RequestParam(required = false) BigDecimal optometryFee,
                                    @RequestParam(required = false) BigDecimal discountAmount,
                                    @RequestParam(required = false) BigDecimal depositAmount,
                                    @RequestParam(required = false) String paymentMethod,
                                    @RequestParam(required = false) String processMode,
                                    @RequestParam(required = false) String deliveryMode,
                                    @RequestParam(required = false) String urgent,
                                    @RequestParam(required = false) String notes) {
        Map<String, Object> result = new HashMap<>();
        StoreMember member = memberRepo.findById(memberId).orElse(null);
        if (member == null || !member.getStoreId().equals(id)) {
            result.put("success", false);
            result.put("error", "会员不存在");
            return result;
        }
        SpectacleOrder order = new SpectacleOrder();
        order.setOrderNo(generateOrderNo());
        order.setStoreId(id);
        order.setMemberId(member.getId());
        order.setConsumerName(MemberNames.of(member));   // MEMBER-NAME-002：订单快照用显示名，避免空名
        order.setConsumerPhone(member.getPhone());
        order.setOrderSource("GUIDE");
        order.setStatus("PENDING_PROCESS");
        order.setPickupCode(String.format("%06d", new Random().nextInt(1000000)));

        // Parse itemsJson to compute total
        BigDecimal total = BigDecimal.ZERO;
        StringBuilder frameSummary = new StringBuilder();
        if (itemsJson != null && !itemsJson.isEmpty()) {
            try {
                com.fasterxml.jackson.databind.ObjectMapper mapper = new com.fasterxml.jackson.databind.ObjectMapper();
                List<Map<String, Object>> items = mapper.readValue(itemsJson,
                    new com.fasterxml.jackson.core.type.TypeReference<List<Map<String, Object>>>() {});
                for (Map<String, Object> item : items) {
                    BigDecimal price = item.get("price") != null ?
                        new BigDecimal(item.get("price").toString()) : BigDecimal.ZERO;
                    int qty = item.get("qty") != null ?
                        Integer.parseInt(item.get("qty").toString()) : 1;
                    BigDecimal subtotal = price.multiply(BigDecimal.valueOf(qty));
                    total = total.add(subtotal);
                    if (frameSummary.length() > 0) frameSummary.append("; ");
                    frameSummary.append(item.getOrDefault("name", ""));
                    if (qty > 1) frameSummary.append(" x").append(qty);
                }
            } catch (Exception e) {
                result.put("success", false);
                result.put("error", "商品数据格式错误: " + e.getMessage());
                return result;
            }
        }
        if (processingFee != null) total = total.add(processingFee);
        if (optometryFee != null) total = total.add(optometryFee);
        if (discountAmount != null) total = total.subtract(discountAmount);
        order.setFrameName(frameSummary.length() > 0 ? frameSummary.toString() : "商品订单");
        order.setFramePrice(total);
        order.setProcessingFee(processingFee);
        order.setTotalAmount(total);
        order.setPaymentMethod(paymentMethod);
        order.setProcessMode(processMode);
        order.setDeliveryMode(deliveryMode);
        order.setUrgent("URGENT".equals(urgent) ? "URGENT" : "NORMAL");
        order.setNotes(notes);
        order.setStaffId(MerchantSessionUtils.currentUserId());
        order.setStaffName(MerchantSessionUtils.currentUsername());
        order.setSubmittedAt(LocalDateTime.now());
        orderRepo.save(order);
        // 同步到前台订单表（线下订单）
        try {
            com.fasterxml.jackson.databind.ObjectMapper mapper = new com.fasterxml.jackson.databind.ObjectMapper();
            List<Map<String, Object>> syncItems = itemsJson != null ? mapper.readValue(itemsJson,
                new com.fasterxml.jackson.core.type.TypeReference<List<Map<String, Object>>>() {}) : null;
            orderSyncService.syncToSiteOrder(order, syncItems);
        } catch (Exception e) {
            orderSyncService.syncToSiteOrder(order, null);
        }
        member.setLastVisitAt(LocalDateTime.now());
        memberRepo.save(member);

        result.put("success", true);
        result.put("orderId", order.getId());
        result.put("orderNo", order.getOrderNo());
        result.put("pickupCode", order.getPickupCode());
        result.put("totalAmount", total);
        result.put("memberName", MemberNames.of(member));
        return result;
    }

    @PostMapping("/stores/{id}/orders/{orderId}/collect")
    @org.springframework.web.bind.annotation.ResponseBody
    public Map<String, Object> collectOrderPayment(@PathVariable Long id,
                                    @PathVariable Long orderId,
                                    @RequestParam BigDecimal amount,
                                    @RequestParam String platform,
                                    @RequestParam(required = false) String ticketNo) {
        Map<String, Object> result = new HashMap<>();
        SpectacleOrder order = orderRepo.findById(orderId).orElse(null);
        if (order == null) {
            result.put("success", false);
            result.put("error", "订单不存在");
            return result;
        }
        // Create payment record
        PaymentRecord record = new PaymentRecord();
        record.setSiteId(id);
        record.setOrderId(orderId);
        record.setOutTradeNo("PAY-" + System.currentTimeMillis());
        record.setPlatform(platform);
        record.setAmount(amount);
        record.setDescription("开单收款");
        record.setStatus("PAID");
        record.setPaidAt(LocalDateTime.now());
        if (ticketNo != null) record.setTicketNo(ticketNo);
        paymentRepo.save(record);

        // Update order status
        order.setStatus("PAID");
        order.setActualPayAmount(amount);
        order.setPayTime(LocalDateTime.now());
        orderRepo.save(order);

        // 2026-11-17（LC-SHARE-FIRSTBUY-1117）：好友首次购买 → 分享人得 ¥30 券。
        // 门店确认收款也是「购买成功」，走同一个触发点（内部已做首单判定与幂等）。
        sharePurchaseRewardTrigger.onOrderPaid(order.getId(), order.getOrderNo());

        result.put("success", true);
        result.put("paymentId", record.getId());
        result.put("outTradeNo", record.getOutTradeNo());
        result.put("message", "收款成功");
        return result;
    }

    @PostMapping("/stores/{id}/orders/{orderId}/deliver")
    @org.springframework.web.bind.annotation.ResponseBody
    public Map<String, Object> setDeliveryMode(@PathVariable Long id,
                                    @PathVariable Long orderId,
                                    @RequestParam String deliveryMode,
                                    @RequestParam(required = false) String expressCompany,
                                    @RequestParam(required = false) String expressNo,
                                    @RequestParam(required = false) String receiverName,
                                    @RequestParam(required = false) String receiverPhone,
                                    @RequestParam(required = false) String receiverAddress) {
        Map<String, Object> result = new HashMap<>();
        SpectacleOrder order = orderRepo.findById(orderId).orElse(null);
        if (order == null) {
            result.put("success", false);
            result.put("error", "订单不存在");
            return result;
        }
        order.setDeliveryMode(deliveryMode);
        if ("EXPRESS".equals(deliveryMode)) {
            order.setExpressCompany(expressCompany);
            order.setExpressNo(expressNo);
            order.setReceiverName(receiverName);
            order.setReceiverPhone(receiverPhone);
            order.setReceiverAddress(receiverAddress);
        }
        // 根据商品属性判断是否需要加工
        String frameName = order.getFrameName();
        boolean needsProcessing = frameName != null && (
            frameName.contains("镜片") || frameName.contains("加工") ||
            frameName.contains("成镜") || frameName.contains("配镜") ||
            frameName.contains("近视") || frameName.contains("老花") ||
            frameName.contains("渐进") || frameName.contains("变色")
        );
        if (needsProcessing) {
            order.setStatus("PENDING_PROCESS");
            order.setProcessingStatus("PENDING");
            order.setProcessingProgress(0);
        } else {
            order.setStatus("PENDING_DELIVERY");
            order.setProcessingStatus("READY");
            order.setProcessingProgress(100);
        }
        orderRepo.save(order);
        result.put("success", true);
        result.put("message", "EXPRESS".equals(deliveryMode) ? "已设置为快递发货" : "已设置为到店自提");
        return result;
    }

    private String generateOrderNo() {
        return "SO" + System.currentTimeMillis() + String.format("%03d", new Random().nextInt(1000));
    }
}
