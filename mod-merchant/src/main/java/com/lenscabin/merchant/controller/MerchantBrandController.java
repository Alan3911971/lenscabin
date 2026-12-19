package com.lenscabin.merchant.controller;

import com.lenscabin.common.entity.Brand;
import com.lenscabin.common.repository.BrandRepository;
import com.lenscabin.common.util.ListStats;
import com.lenscabin.merchant.config.MerchantSessionUtils;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.util.List;

/** 门店后台 — 品牌管理 */
@Controller
@RequestMapping("/merchant/brands")
public class MerchantBrandController {

    private final BrandRepository brandRepo;

    public MerchantBrandController(BrandRepository brandRepo) {
        this.brandRepo = brandRepo;
    }

    @GetMapping({"", "/"})
    public String list(Model model) {
        Long storeId = MerchantSessionUtils.currentStoreId();
        List<Brand> brands = storeId != null ? brandRepo.findByStoreIdOrderByCreatedAtDesc(storeId) : List.of();
        model.addAttribute("brands", brands);
        model.addAttribute("pageTitle", "品牌管理");
        // 指标卡（2026-12-17 列表页标准块）：口径为全量品牌，不受页面筛选影响
        long active = brands.stream().filter(b -> "ACTIVE".equals(b.getStatus())).count();
        long disabled = brands.size() - active;
        model.addAttribute("stats", ListStats.of(
                ListStats.stat("品牌总数", brands.size()),
                ListStats.stat("启用中", active, "ok"),
                ListStats.stat("已停用", disabled, "warn")
        ));
        return "brands";
    }

    @PostMapping("/save")
    public String save(@RequestParam(required = false) Long id,
                       @RequestParam String name,
                       @RequestParam(required = false) String logoUrl,
                       @RequestParam(required = false) String description,
                       RedirectAttributes ra) {
        Long storeId = MerchantSessionUtils.currentStoreId();
        Brand b = id != null ? brandRepo.findById(id).orElse(new Brand()) : new Brand();
        b.setStoreId(storeId);
        b.setName(name);
        b.setLogoUrl(logoUrl);
        b.setDescription(description);
        brandRepo.save(b);
        ra.addFlashAttribute("success", "品牌已保存：" + name);
        return "redirect:/merchant/brands";
    }

    @PostMapping("/toggle/{id}")
    public String toggle(@PathVariable Long id, RedirectAttributes ra) {
        brandRepo.findById(id).ifPresent(b -> {
            b.setStatus("ACTIVE".equals(b.getStatus()) ? "DISABLED" : "ACTIVE");
            brandRepo.save(b);
        });
        ra.addFlashAttribute("success", "品牌状态已切换");
        return "redirect:/merchant/brands";
    }
}
