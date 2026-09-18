package com.lenscabin.merchant.controller;

import com.lenscabin.common.entity.CouponRecord;
import com.lenscabin.common.repository.CouponRecordRepository;
import com.lenscabin.merchant.config.MerchantSessionUtils;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;

import java.util.List;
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
        if (status != null && !status.isEmpty()) {
            list = list.stream().filter(r -> status.equals(r.getStatus())).collect(Collectors.toList());
        }
        model.addAttribute("records", list);
        model.addAttribute("status", status);
        model.addAttribute("pageTitle", "优惠券发放记录");
        return "marketing/coupon-records";
    }
}
