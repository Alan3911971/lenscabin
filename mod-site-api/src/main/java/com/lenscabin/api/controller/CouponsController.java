package com.lenscabin.api.controller;

import com.lenscabin.common.entity.Coupon;
import com.lenscabin.common.entity.CouponRecord;
import com.lenscabin.common.repository.CouponRecordRepository;
import com.lenscabin.common.repository.CouponRepository;
import com.lenscabin.common.repository.StoreMemberRepository;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import jakarta.servlet.http.HttpServletRequest;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 会员中心 - 我的卡券（C 端）
 * <ul>
 *   <li>GET /api/v1/coupons?memberId=  我的卡券（coupon_record join coupon，含状态 AVAILABLE/USED/EXPIRED）</li>
 *   <li>2026-11-17（LC-MP-COUNTER-1117）：memberId 可省略，改带 Authorization token，
 *       按 userId 反查会员 —— 小程序端没有 memberId，此前优惠券页因此一直用本地假数据。</li>
 * </ul>
 *
 * @author reasonix
 * @since 2026-08-17
 */
@RestController
@RequestMapping("/api/v1/coupons")
public class CouponsController {

    private final CouponRecordRepository couponRecordRepo;
    private final CouponRepository couponRepo;
    private final StoreMemberRepository storeMemberRepo;

    public CouponsController(CouponRecordRepository couponRecordRepo, CouponRepository couponRepo,
                             StoreMemberRepository storeMemberRepo) {
        this.couponRecordRepo = couponRecordRepo;
        this.couponRepo = couponRepo;
        this.storeMemberRepo = storeMemberRepo;
    }

    /** 我的卡券列表（记录 + 券面信息 + 状态） */
    @GetMapping
    public ResponseEntity<Map<String, Object>> list(@RequestParam(required = false) Long memberId,
                                                    HttpServletRequest request) {
        // memberId 缺省时走 token（小程序登录态），两路都不命中才拒绝
        Long mid = memberId;
        if (mid == null) {
            Long userId = ApiAuthController.resolveUserId(request);
            if (userId != null) {
                var members = storeMemberRepo.findByUserId(userId);
                if (!members.isEmpty()) mid = members.get(0).getId();
            }
        }
        Map<String, Object> r = new HashMap<>();
        if (mid == null) {
            r.put("success", false);
            r.put("error", "memberId 与登录态均缺失");
            return ResponseEntity.status(401).body(r);
        }
        List<CouponRecord> records = couponRecordRepo.findByMemberIdOrderByClaimedAtDesc(mid);
        LocalDateTime now = LocalDateTime.now();
        List<Map<String, Object>> items = new ArrayList<>();
        for (CouponRecord rec : records) {
            Map<String, Object> item = new HashMap<>();
            item.put("recordId", rec.getId());
            item.put("status", rec.getStatus());
            item.put("claimedAt", rec.getClaimedAt());
            item.put("usedAmount", rec.getUsedAmount());
            item.put("usedAt", rec.getUsedAt());
            // 券面信息
            Coupon c = rec.getCouponId() != null ? couponRepo.findById(rec.getCouponId()).orElse(null) : null;
            if (c != null) {
                item.put("couponId", c.getId());
                item.put("title", c.getTitle());
                item.put("couponType", c.getCouponType());
                item.put("discountAmount", c.getDiscountAmount());
                item.put("thresholdAmount", c.getThresholdAmount());
                item.put("discountRate", c.getDiscountRate());
                item.put("startTime", c.getStartTime());
                item.put("endTime", c.getEndTime());
                // 过期状态兜底（记录 AVAILABLE 但券已过期）
                if ("AVAILABLE".equals(rec.getStatus())
                        && c.getEndTime() != null && c.getEndTime().isBefore(now)) {
                    item.put("status", "EXPIRED");
                }
            } else {
                item.put("title", "(券已下架)");
            }
            items.add(item);
        }
        r.put("success", true);
        r.put("count", items.size());
        r.put("list", items);
        return ResponseEntity.ok(r);
    }
}
