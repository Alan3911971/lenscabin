package com.lenscabin.merchant.controller;

import com.lenscabin.common.entity.PrescriptionPackage;
import com.lenscabin.common.repository.PrescriptionPackageRepository;
import com.lenscabin.common.util.ListStats;
import com.lenscabin.merchant.config.MerchantSessionUtils;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.math.BigDecimal;
import java.util.List;
import java.util.Objects;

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
        List<PrescriptionPackage> packages = storeId != null
                ? pkgRepo.findByStoreIdOrderByCreatedAtDesc(storeId)
                : List.of();
        // 指标卡统计口径：全量配镜套餐（页面无筛选条件，全量=当前列表）
        long totalCount = packages.size();
        long activeCount = packages.stream().filter(p -> "ACTIVE".equals(p.getStatus())).count();
        long disabledCount = packages.stream().filter(p -> "DISABLED".equals(p.getStatus())).count();
        BigDecimal avgPrice = packages.stream()
                .map(PrescriptionPackage::getPrice)
                .filter(Objects::nonNull)
                .reduce(BigDecimal.ZERO, BigDecimal::add)
                .divide(BigDecimal.valueOf(Math.max(1, packages.size())), 2, java.math.RoundingMode.HALF_UP);

        model.addAttribute("packages", packages);
        model.addAttribute("stats", ListStats.of(
                ListStats.stat("套餐总数", totalCount),
                ListStats.stat("生效中", activeCount, "ok"),
                ListStats.stat("已停用", disabledCount),
                ListStats.stat("平均价格", "¥" + avgPrice, "accent")
        ));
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
