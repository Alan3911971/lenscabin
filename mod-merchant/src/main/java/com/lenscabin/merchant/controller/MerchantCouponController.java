package com.lenscabin.merchant.controller;

import com.lenscabin.common.entity.Coupon;
import com.lenscabin.common.repository.CouponRepository;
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
        model.addAttribute("coupons", storeId != null ? couponRepo.findByStoreIdOrderByCreatedAtDesc(storeId) : List.of());
        model.addAttribute("pageTitle", "优惠券");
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

