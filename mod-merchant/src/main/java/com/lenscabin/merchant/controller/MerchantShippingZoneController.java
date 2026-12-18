package com.lenscabin.merchant.controller;

import com.lenscabin.common.entity.ShippingZone;
import com.lenscabin.common.repository.ShippingZoneRepository;
import com.lenscabin.common.util.ListStats;
import com.lenscabin.merchant.config.MerchantSessionUtils;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;

/** 门店后台 — 运费模板(物流运费/运费设置/配送区域) */
@Controller
@RequestMapping("/merchant/shipping-zones")
public class MerchantShippingZoneController {

    private final ShippingZoneRepository zoneRepo;

    public MerchantShippingZoneController(ShippingZoneRepository zoneRepo) {
        this.zoneRepo = zoneRepo;
    }

    @GetMapping({"", "/"})
    public String list(Model model) {
        Long storeId = MerchantSessionUtils.currentStoreId();
        List<ShippingZone> zones = storeId != null ? zoneRepo.findByStoreId(storeId) : List.of();
        model.addAttribute("zones", zones);
        model.addAttribute("pageTitle", "运费模板");
        // 指标卡（2026-12-17 列表页标准块）：口径为全量运费模板，不受页面筛选影响
        long active = zones.stream().filter(z -> "ACTIVE".equals(z.getStatus())).count();
        BigDecimal baseSum = zones.stream()
                .map(z -> z.getBaseFee() != null ? z.getBaseFee() : BigDecimal.ZERO)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal avgBase = zones.isEmpty() ? BigDecimal.ZERO
                : baseSum.divide(BigDecimal.valueOf(zones.size()), 2, RoundingMode.HALF_UP);
        model.addAttribute("stats", ListStats.of(
                ListStats.stat("运费模板总数", zones.size()),
                ListStats.stat("启用中", active, "ok"),
                ListStats.stat("已停用", zones.size() - active, "warn"),
                ListStats.stat("平均首重费", "¥" + avgBase, "accent")
        ));
        return "shipping-zones";
    }

    @PostMapping("/save")
    public String save(@RequestParam(required = false) Long id,
                       @RequestParam String zoneName,
                       @RequestParam(required = false) String regions,
                       @RequestParam BigDecimal baseFee,
                       @RequestParam(defaultValue = "0") BigDecimal perKgFee,
                       @RequestParam(required = false) BigDecimal freeThreshold,
                       @RequestParam(defaultValue = "3") int estimatedDays,
                       RedirectAttributes ra) {
        Long storeId = MerchantSessionUtils.currentStoreId();
        ShippingZone z = id != null ? zoneRepo.findById(id).orElse(new ShippingZone()) : new ShippingZone();
        z.setStoreId(storeId);
        z.setZoneName(zoneName);
        z.setRegions(regions);
        z.setBaseFee(baseFee);
        z.setPerKgFee(perKgFee);
        z.setFreeThreshold(freeThreshold);
        z.setEstimatedDays(estimatedDays);
        zoneRepo.save(z);
        ra.addFlashAttribute("success", "运费模板已保存：" + zoneName);
        return "redirect:/merchant/shipping-zones";
    }

    @PostMapping("/toggle/{id}")
    public String toggle(@PathVariable Long id, RedirectAttributes ra) {
        zoneRepo.findById(id).ifPresent(z -> {
            z.setStatus("ACTIVE".equals(z.getStatus()) ? "DISABLED" : "ACTIVE");
            zoneRepo.save(z);
        });
        ra.addFlashAttribute("success", "模板状态已切换");
        return "redirect:/merchant/shipping-zones";
    }
}
