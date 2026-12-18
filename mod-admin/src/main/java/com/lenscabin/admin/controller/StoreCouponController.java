package com.lenscabin.admin.controller;

import com.lenscabin.admin.config.SessionUtils;
import com.lenscabin.common.entity.Coupon;
import com.lenscabin.common.repository.CouponRepository;
import com.lenscabin.common.util.ListStats;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 门店后台 — 优惠券管理
 */
@Controller
@RequestMapping("/admin/store/promotion/coupons")
public class StoreCouponController {

    private final CouponRepository couponRepo;

    public StoreCouponController(CouponRepository couponRepo) {
        this.couponRepo = couponRepo;
    }

    @GetMapping({"", "/"})
    public String list(Model model) {
        Long storeId = SessionUtils.currentStoreIdOrDefault();
        List<Coupon> coupons = couponRepo.findByStoreIdOrderByCreatedAtDesc(storeId);
        model.addAttribute("coupons", coupons);
        long activeCount = coupons.stream().filter(c -> "ACTIVE".equals(c.getStatus())).count();
        long draftCount = coupons.stream().filter(c -> "DRAFT".equals(c.getStatus())).count();
        long endedCount = coupons.stream().filter(c -> "ENDED".equals(c.getStatus())).count();
        model.addAttribute("stats", ListStats.of(
                ListStats.stat("优惠券", coupons.size(), "accent"),
                ListStats.stat("生效中", activeCount, "ok"),
                ListStats.stat("草稿", draftCount, "warn"),
                ListStats.stat("已结束", endedCount)));
        model.addAttribute("pageTitle", "优惠券");
        return "admin/store/coupon/list";
    }

    @GetMapping("/create")
    public String create(Model model) {
        model.addAttribute("pageTitle", "新建优惠券");
        return "admin/store/coupon/form";
    }

    @PostMapping("/save")
    public String save(@RequestParam String title,
                       @RequestParam String couponType,
                       @RequestParam(required = false) BigDecimal discountAmount,
                       @RequestParam(required = false) BigDecimal thresholdAmount,
                       @RequestParam String startTime,
                       @RequestParam String endTime,
                       RedirectAttributes ra) {
        Coupon c = new Coupon();
        c.setStoreId(SessionUtils.currentStoreIdOrDefault());
        c.setTitle(title);
        c.setCouponType(couponType);
        c.setDiscountAmount(discountAmount);
        c.setThresholdAmount(thresholdAmount);
        c.setStartTime(LocalDateTime.parse(startTime));
        c.setEndTime(LocalDateTime.parse(endTime));
        c.setStatus("ACTIVE");
        couponRepo.save(c);
        ra.addFlashAttribute("success", "优惠券创建成功");
        return "redirect:/admin/store/promotion/coupons/";
    }
}
