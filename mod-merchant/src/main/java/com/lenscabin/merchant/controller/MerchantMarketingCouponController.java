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
import java.util.*;
import java.util.stream.Collectors;

/** 商家后台 - 优惠券管理（营销中心） */
@Controller
@RequestMapping("/merchant/marketing/coupons")
public class MerchantMarketingCouponController {

    private final CouponRepository couponRepo;

    public MerchantMarketingCouponController(CouponRepository couponRepo) {
        this.couponRepo = couponRepo;
    }

    @GetMapping({"", "/"})
    public String list(@RequestParam(required = false) String type,
                       @RequestParam(required = false) String channel,
                       @RequestParam(required = false) String status,
                       @RequestParam(required = false) String keyword,
                       Model model) {
        Long storeId = MerchantSessionUtils.currentStoreId();
        List<Coupon> list = storeId != null ? couponRepo.findByStoreIdOrderByCreatedAtDesc(storeId) : List.of();
        if (type != null && !type.isEmpty()) {
            list = list.stream().filter(c -> type.equals(c.getCouponType())).collect(Collectors.toList());
        }
        if (channel != null && !channel.isEmpty()) {
            list = list.stream().filter(c -> channel.equals(c.getChannel())).collect(Collectors.toList());
        }
        if (status != null && !status.isEmpty()) {
            list = list.stream().filter(c -> status.equals(c.getStatus())).collect(Collectors.toList());
        }
        if (keyword != null && !keyword.isEmpty()) {
            String kw = keyword.trim().toLowerCase();
            list = list.stream().filter(c -> (c.getTitle() != null && c.getTitle().toLowerCase().contains(kw))
                    || (c.getCouponNo() != null && c.getCouponNo().toLowerCase().contains(kw))).collect(Collectors.toList());
        }
        model.addAttribute("coupons", list);
        model.addAttribute("type", type);
        model.addAttribute("channel", channel);
        model.addAttribute("status", status);
        model.addAttribute("keyword", keyword);
        model.addAttribute("pageTitle", "优惠券管理");
        return "marketing/coupons";
    }

    @PostMapping("/save")
    public String save(@RequestParam(required = false) Long id,
                       @RequestParam String title,
                       @RequestParam(defaultValue = "FULL_REDUCTION") String couponType,
                       @RequestParam(required = false) BigDecimal discountAmount,
                       @RequestParam(required = false) BigDecimal thresholdAmount,
                       @RequestParam(required = false) BigDecimal discountRate,
                       @RequestParam(defaultValue = "ALL") String channel,
                       @RequestParam(defaultValue = "ALL") String applicableScope,
                       @RequestParam(defaultValue = "1") int limitPerPerson,
                       @RequestParam(defaultValue = "100") int totalQuantity,
                       @RequestParam(required = false) String startTime,
                       @RequestParam(required = false) String endTime,
                       @RequestParam(required = false) String status,
                       @RequestParam(required = false) String remark,
                       RedirectAttributes ra) {
        Long storeId = MerchantSessionUtils.currentStoreId();
        Coupon c = id != null ? couponRepo.findById(id).orElse(new Coupon()) : new Coupon();
        c.setStoreId(storeId != null ? storeId : 0L);
        c.setTitle(title);
        c.setCouponType(couponType);
        c.setDiscountAmount(discountAmount);
        c.setThresholdAmount(thresholdAmount);
        c.setDiscountRate(discountRate);
        c.setChannel(channel);
        c.setApplicableScope(applicableScope);
        c.setLimitPerPerson(limitPerPerson);
        c.setTotalQuantity(totalQuantity);
        c.setStartTime(parseTime(startTime));
        c.setEndTime(parseTime(endTime));
        c.setRemark(remark);
        if (c.getCouponNo() == null) c.setCouponNo("CPN" + System.currentTimeMillis());
        if (status != null && !status.isEmpty()) c.setStatus(status);
        else if (c.getStatus() == null) c.setStatus("DRAFT");
        couponRepo.save(c);
        ra.addFlashAttribute("success", "优惠券已保存：" + title);
        return "redirect:/merchant/marketing/coupons";
    }

    @PostMapping("/toggle/{id}")
    public String toggle(@PathVariable Long id, RedirectAttributes ra) {
        couponRepo.findById(id).ifPresent(c -> {
            c.setStatus("ACTIVE".equals(c.getStatus()) ? "DRAFT" : "ACTIVE");
            couponRepo.save(c);
        });
        ra.addFlashAttribute("success", "优惠券状态已切换");
        return "redirect:/merchant/marketing/coupons";
    }

    private LocalDateTime parseTime(String t) {
        if (t == null || t.isBlank()) return null;
        return t.length() == 16 ? LocalDateTime.parse(t + ":00") : LocalDateTime.parse(t);
    }
}
