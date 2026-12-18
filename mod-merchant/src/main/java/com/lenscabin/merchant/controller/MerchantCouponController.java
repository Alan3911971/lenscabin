package com.lenscabin.merchant.controller;

import com.lenscabin.common.entity.Coupon;
import com.lenscabin.common.repository.CouponRepository;
import com.lenscabin.common.util.ListStats;
import com.lenscabin.merchant.config.MerchantSessionUtils;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

/** 门店后台 — 优惠券 */
@Controller
@RequestMapping("/merchant/coupons")
public class MerchantCouponController {

    private final CouponRepository couponRepo;

    public MerchantCouponController(CouponRepository couponRepo) {
        this.couponRepo = couponRepo;
    }

    @GetMapping({"", "/"})
    public String list(Model model) {
        Long storeId = MerchantSessionUtils.currentStoreId();
        List<Coupon> coupons = storeId != null ? couponRepo.findByStoreIdOrderByCreatedAtDesc(storeId) : List.of();
        model.addAttribute("coupons", coupons);
        model.addAttribute("pageTitle", "优惠券");
        // 指标卡（2026-12-17 列表页标准块）：口径为全量优惠券，不受页面筛选影响
        long active = coupons.stream().filter(c -> "ACTIVE".equals(c.getStatus())).count();
        long draft = coupons.stream().filter(c -> "DRAFT".equals(c.getStatus())).count();
        long ended = coupons.stream().filter(c -> "ENDED".equals(c.getStatus()) || "CANCELLED".equals(c.getStatus())).count();
        int totalQty = coupons.stream().mapToInt(c -> c.getTotalQuantity()).sum();
        int usedQty = coupons.stream().mapToInt(c -> c.getUsedQuantity()).sum();
        model.addAttribute("stats", ListStats.of(
                ListStats.stat("优惠券总数", coupons.size()),
                ListStats.stat("生效中", active, "ok"),
                ListStats.stat("未生效", draft, "warn"),
                ListStats.stat("已结束", ended, "danger"),
                ListStats.stat("总发放量", totalQty, "accent"),
                ListStats.stat("已核销", usedQty, "ok")
        ));
        return "coupons";
    }

    @PostMapping("/save")
    public String save(@RequestParam(required = false) Long id,
                       @RequestParam String title,
                       @RequestParam(defaultValue = "FULL_REDUCTION") String couponType,
                       @RequestParam(required = false) BigDecimal discountAmount,
                       @RequestParam(required = false) BigDecimal thresholdAmount,
                       @RequestParam(defaultValue = "1") int limitPerPerson,
                       @RequestParam(defaultValue = "100") int totalQuantity,
                       @RequestParam(required = false) String startTime,
                       @RequestParam(required = false) String endTime,
                       RedirectAttributes ra) {
        Long storeId = MerchantSessionUtils.currentStoreId();
        Coupon c = id != null ? couponRepo.findById(id).orElse(new Coupon()) : new Coupon();
        c.setStoreId(storeId);
        c.setTitle(title);
        c.setCouponType(couponType);
        c.setDiscountAmount(discountAmount);
        c.setThresholdAmount(thresholdAmount);
        c.setLimitPerPerson(limitPerPerson);
        c.setTotalQuantity(totalQuantity);
        c.setStartTime(parseTime(startTime));
        c.setEndTime(parseTime(endTime));
        if (c.getStatus() == null) c.setStatus("DRAFT");
        couponRepo.save(c);
        ra.addFlashAttribute("success", "优惠券已保存：" + title);
        return "redirect:/merchant/coupons";
    }

    private java.time.LocalDateTime parseTime(String t) {
        if (t == null || t.isBlank()) return null;
        return t.length() == 16 ? java.time.LocalDateTime.parse(t + ":00") : java.time.LocalDateTime.parse(t);
    }

    @PostMapping("/toggle/{id}")
    public String toggle(@PathVariable Long id, RedirectAttributes ra) {
        couponRepo.findById(id).ifPresent(c -> {
            c.setStatus("ACTIVE".equals(c.getStatus()) ? "DRAFT" : "ACTIVE");
            couponRepo.save(c);
        });
        ra.addFlashAttribute("success", "优惠券状态已切换");
        return "redirect:/merchant/coupons";
    }
}

