package com.lenscabin.merchant.controller;

import com.lenscabin.common.entity.PrescriptionPackage;
import com.lenscabin.common.repository.PrescriptionPackageRepository;
import com.lenscabin.merchant.config.MerchantSessionUtils;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.math.BigDecimal;
import java.util.List;

/** 门店后台 — 配镜套餐 */
@Controller
@RequestMapping("/merchant/optical-packages")
public class MerchantOpticalPackageController {

    private final PrescriptionPackageRepository pkgRepo;

    public MerchantOpticalPackageController(PrescriptionPackageRepository pkgRepo) {
        this.pkgRepo = pkgRepo;
    }

    @GetMapping({"", "/"})
    public String list(Model model) {
        Long storeId = MerchantSessionUtils.currentStoreId();
        model.addAttribute("packages", storeId != null ? pkgRepo.findByStoreIdOrderByCreatedAtDesc(storeId) : List.of());
        model.addAttribute("pageTitle", "配镜套餐");
        return "optical-packages";
    }

    @PostMapping("/save")
    public String save(@RequestParam(required = false) Long id,
                       @RequestParam String packageName,
                       @RequestParam(required = false) String description,
                       @RequestParam BigDecimal price,
                       @RequestParam(required = false) String productIds,
                       RedirectAttributes ra) {
        Long storeId = MerchantSessionUtils.currentStoreId();
        PrescriptionPackage p = id != null ? pkgRepo.findById(id).orElse(new PrescriptionPackage()) : new PrescriptionPackage();
        p.setStoreId(storeId);
        p.setPackageName(packageName);
        p.setDescription(description);
        p.setPrice(price);
        p.setProductIds(productIds);
        if (p.getStatus() == null) p.setStatus("ACTIVE");
        pkgRepo.save(p);
        ra.addFlashAttribute("success", "配镜套餐已保存：" + packageName);
        return "redirect:/merchant/optical-packages";
    }

    @PostMapping("/toggle/{id}")
    public String toggle(@PathVariable Long id, RedirectAttributes ra) {
        pkgRepo.findById(id).ifPresent(p -> {
            p.setStatus("ACTIVE".equals(p.getStatus()) ? "DISABLED" : "ACTIVE");
            pkgRepo.save(p);
        });
        ra.addFlashAttribute("success", "套餐状态已切换");
        return "redirect:/merchant/optical-packages";
    }
}
