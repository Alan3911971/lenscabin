package com.lenscabin.merchant.controller;

import com.lenscabin.common.entity.ShippingZone;
import com.lenscabin.common.repository.ShippingZoneRepository;
import com.lenscabin.merchant.config.MerchantSessionUtils;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.math.BigDecimal;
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
        model.addAttribute("zones", storeId != null ? zoneRepo.findByStoreId(storeId) : List.of());
        model.addAttribute("pageTitle", "运费模板");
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
