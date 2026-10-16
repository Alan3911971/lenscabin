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
     * @param userId  可选：传了才计算该用户是否首单（结算页据此展示折扣行，真正打折仍在下单接口后端计算）
     */
    @GetMapping("/config")
    public ResponseEntity<Map<String, Object>> config(@RequestParam(defaultValue = "1") Long storeId,
                                                      @RequestParam(required = false) Long userId) {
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
        r.put("noticeText", noticeOn ? c.getNoticeText() : null);
        r.put("discountRate", c != null && c.getDiscountRate() != null ? c.getDiscountRate() : new BigDecimal("0.80"));
        r.put("endTime", c != null && c.getEndTime() != null ? c.getEndTime().toString() : null);

        // 是否首单：该用户无已支付订单（PAID/SHIPPED/DELIVERED/COMPLETED）
        boolean isFirst = false;
        if (userId != null) {
            try {
                isFirst = orderRepo.countByUserIdAndStatusIn(userId,
                        java.util.List.of("PAID", "SHIPPED", "DELIVERED", "COMPLETED")) == 0;
            } catch (Exception e) {
                isFirst = false;
            }
        }
        r.put("isFirst", isFirst);
        return ResponseEntity.ok(r);
    }
}
