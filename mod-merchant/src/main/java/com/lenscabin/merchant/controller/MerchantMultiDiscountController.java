package com.lenscabin.merchant.controller;

import com.lenscabin.common.entity.MultiDiscount;
import com.lenscabin.common.repository.MultiDiscountRepository;
import com.lenscabin.merchant.config.MerchantSessionUtils;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.math.BigDecimal;
import java.util.List;

/** 门店后台 — 多副折扣 */
@Controller
@RequestMapping("/merchant/multi-discounts")
public class MerchantMultiDiscountController {

    private final MultiDiscountRepository discountRepo;

    public MerchantMultiDiscountController(MultiDiscountRepository discountRepo) {
        this.discountRepo = discountRepo;
    }

    @GetMapping({"", "/"})
    public String list(Model model) {
        Long storeId = MerchantSessionUtils.currentStoreId();
        model.addAttribute("discounts", storeId != null ? discountRepo.findByStoreIdOrderByCreatedAtDesc(storeId) : List.of());
        model.addAttribute("pageTitle", "多副折扣");
        return "multi-discounts";
    }

    @PostMapping("/save")
    public String save(@RequestParam(required = false) Long id,
                       @RequestParam(defaultValue = "2") int count,
                       @RequestParam(defaultValue = "0.90") BigDecimal discountPercent,
                       RedirectAttributes ra) {
        Long storeId = MerchantSessionUtils.currentStoreId();
        MultiDiscount d = id != null ? discountRepo.findById(id).orElse(new MultiDiscount()) : new MultiDiscount();
        d.setStoreId(storeId);
        d.setCount(count);
        d.setDiscountPercent(discountPercent);
        discountRepo.save(d);
        ra.addFlashAttribute("success", "多副折扣已保存");
        return "redirect:/merchant/multi-discounts";
    }

    @PostMapping("/toggle/{id}")
    public String toggle(@PathVariable Long id, RedirectAttributes ra) {
        discountRepo.findById(id).ifPresent(d -> {
            d.setStatus("ACTIVE".equals(d.getStatus()) ? "DISABLED" : "ACTIVE");
            discountRepo.save(d);
        });
        ra.addFlashAttribute("success", "折扣状态已切换");
        return "redirect:/merchant/multi-discounts";
    }
}
