package com.lenscabin.merchant.controller;

import com.lenscabin.common.entity.CouponRecord;
import com.lenscabin.common.repository.CouponRecordRepository;
import com.lenscabin.common.util.ListStats;
import com.lenscabin.merchant.config.MerchantSessionUtils;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.util.List;
import java.util.Objects;
import java.util.stream.Collectors;

/** 商家后台 - 优惠券发放/使用记录（营销中心） */
@Controller
@RequestMapping("/merchant/marketing/coupon-records")
public class MerchantMarketingCouponRecordController {

    private final CouponRecordRepository couponRecordRepo;

    public MerchantMarketingCouponRecordController(CouponRecordRepository couponRecordRepo) {
        this.couponRecordRepo = couponRecordRepo;
    }

    @GetMapping({"", "/"})
    public String list(@RequestParam(required = false) String status, Model model) {
        Long storeId = MerchantSessionUtils.currentStoreId();
        List<CouponRecord> list = storeId != null
                ? couponRecordRepo.findByStoreIdOrderByClaimedAtDesc(storeId)
                : List.of();

        // 指标卡统计口径：基于全量记录（不受当前筛选影响），避免"筛选后数字变小"误导。
        long totalCount = list.size();
        long availableCount = list.stream().filter(r -> "AVAILABLE".equals(r.getStatus())).count();
        long usedCount = list.stream().filter(r -> "USED".equals(r.getStatus())).count();
        long expiredCount = list.stream().filter(r -> "EXPIRED".equals(r.getStatus())).count();
        BigDecimal usedAmount = list.stream()
                .filter(r -> "USED".equals(r.getStatus()))
                .map(CouponRecord::getUsedAmount)
                .filter(Objects::nonNull)
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        if (status != null && !status.isEmpty()) {
            list = list.stream().filter(r -> status.equals(r.getStatus())).collect(Collectors.toList());
        }
        model.addAttribute("records", list);
        model.addAttribute("status", status);
        model.addAttribute("stats", ListStats.of(
                ListStats.stat("发放总数", totalCount),
                ListStats.stat("未使用", availableCount, "accent"),
                ListStats.stat("已使用", usedCount, "ok"),
                ListStats.stat("已过期", expiredCount, "warn"),
                ListStats.stat("抵扣总额", "¥" + usedAmount, "accent")
        ));
        model.addAttribute("pageTitle", "优惠券发放记录");
        return "marketing/coupon-records";
    }
}
