package com.lenscabin.api.controller;

import com.lenscabin.common.entity.FirstOrderDiscount;
import com.lenscabin.common.repository.FirstOrderDiscountRepository;
import com.lenscabin.common.repository.OrderRepository;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.Map;

/**
 * 公开接口：新用户首单优惠配置（小程序首页公告 + 结算页折扣展示读取）
 * GET /api/v1/public/first-order/config?storeId=1
 * 返回 active=true 才代表当前真实生效（启用 且 未过期）
 */
@RestController
@RequestMapping("/api/v1/public/first-order")
public class FirstOrderDiscountApiController {

    private final FirstOrderDiscountRepository repo;
    private final OrderRepository orderRepo;

    public FirstOrderDiscountApiController(FirstOrderDiscountRepository repo, OrderRepository orderRepo) {
        this.repo = repo;
        this.orderRepo = orderRepo;
    }

    /**
     * @param storeId 门店
     * @param userId  可选：传了按用户 id 判首单（小程序端登录用户）
     * @param phone   可选：userId 为空时按手机号判首单（PC 网站端 —— PC 站 localStorage 的
     *                lenscabin_user 只有 nickname/phone、<b>没有 id</b>，只能按手机号判；
     *                与 SiteOrderController.createOrder 的下单判首单口径保持一致）
     */
    @GetMapping("/config")
    public ResponseEntity<Map<String, Object>> config(@RequestParam(defaultValue = "1") Long storeId,
                                                      @RequestParam(required = false) Long userId,
                                                      @RequestParam(required = false) String phone) {
        Map<String, Object> r = new HashMap<>();
        FirstOrderDiscount c = repo.findFirstByStoreId(storeId).orElse(null);

        boolean enabled = c != null && c.getEnabled() != null && c.getEnabled() == 1;
        boolean active = enabled && (c.getEndTime() == null || LocalDateTime.now().isBefore(c.getEndTime()));
        boolean noticeOn = active && c != null && c.getNoticeEnabled() != null && c.getNoticeEnabled() == 1
                && c.getNoticeText() != null && !c.getNoticeText().trim().isEmpty();

        r.put("success", true);
        r.put("enabled", enabled);
        r.put("active", active);                     // 当前是否真实生效
        r.put("noticeEnabled", noticeOn);            // 是否在首页展示公告
        // 最终文案：已自动追加活动截止时间（取自后台「活动到期时间」），长期有效时不追加
        r.put("noticeText", noticeOn && c != null ? c.noticeTextWithDeadline() : null);
        r.put("discountRate", c != null && c.getDiscountRate() != null ? c.getDiscountRate() : new BigDecimal("0.80"));
        r.put("endTime", c != null && c.getEndTime() != null ? c.getEndTime().toString() : null);

        // 是否首单：无已支付订单（PAID/SHIPPED/DELIVERED/COMPLETED）
        // 优先按 userId；PC 网站端没有 userId，改按手机号判（与下单接口口径一致）
        boolean isFirst = false;
        try {
            java.util.List<String> paidStatuses = java.util.List.of("PAID", "SHIPPED", "DELIVERED", "COMPLETED");
            if (userId != null) {
                isFirst = orderRepo.countByUserIdAndStatusIn(userId, paidStatuses) == 0;
            } else if (phone != null && !phone.trim().isEmpty()) {
                isFirst = orderRepo.countByPhoneAndStatusIn(phone.trim(), paidStatuses) == 0;
            }
        } catch (Exception e) {
            isFirst = false;
        }
        r.put("isFirst", isFirst);
        return ResponseEntity.ok(r);
    }
}
