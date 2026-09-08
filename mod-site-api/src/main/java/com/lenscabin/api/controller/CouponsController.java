package com.lenscabin.api.controller;

import com.lenscabin.common.entity.Coupon;
import com.lenscabin.common.entity.CouponRecord;
import com.lenscabin.common.repository.CouponRecordRepository;
import com.lenscabin.common.repository.CouponRepository;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 会员中心 - 我的卡券（C 端）
 * <ul>
 *   <li>GET /api/v1/coupons?memberId=  我的卡券（coupon_record join coupon，含状态 AVAILABLE/USED/EXPIRED）</li>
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

    public CouponsController(CouponRecordRepository couponRecordRepo, CouponRepository couponRepo) {
        this.couponRecordRepo = couponRecordRepo;
        this.couponRepo = couponRepo;
    }

    /** 我的卡券列表（记录 + 券面信息 + 状态） */
    @GetMapping
    public ResponseEntity<Map<String, Object>> list(@RequestParam Long memberId) {
        Map<String, Object> r = new HashMap<>();
        List<CouponRecord> records = couponRecordRepo.findByMemberIdOrderByClaimedAtDesc(memberId);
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
            Coupon c = couponRepo.findById(rec.getCouponId()).orElse(null);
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
