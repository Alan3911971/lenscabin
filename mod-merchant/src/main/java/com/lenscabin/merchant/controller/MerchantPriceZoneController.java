package com.lenscabin.merchant.controller;

import com.lenscabin.common.entity.PriceZone;
import com.lenscabin.common.repository.PriceZoneRepository;
import com.lenscabin.merchant.config.MerchantSessionUtils;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.util.List;

/** 门店后台 — 价格专区 */
@Controller
@RequestMapping("/merchant/price-zones")
public class MerchantPriceZoneController {

    private final PriceZoneRepository zoneRepo;

    public MerchantPriceZoneController(PriceZoneRepository zoneRepo) {
        this.zoneRepo = zoneRepo;
    }

    @GetMapping({"", "/"})
    public String list(Model model) {
        Long storeId = MerchantSessionUtils.currentStoreId();
        model.addAttribute("zones", storeId != null ? zoneRepo.findByStoreIdOrderByCreatedAtDesc(storeId) : List.of());
        model.addAttribute("pageTitle", "价格专区");
        return "price-zones";
    }

    @PostMapping("/save")
    public String save(@RequestParam(required = false) Long id,
                       @RequestParam String zoneName,
                       @RequestParam(defaultValue = "0") int sortOrder,
                       @RequestParam(required = false) String description,
                       RedirectAttributes ra) {
        Long storeId = MerchantSessionUtils.currentStoreId();
        PriceZone z = id != null ? zoneRepo.findById(id).orElse(new PriceZone()) : new PriceZone();
        z.setStoreId(storeId);
        z.setZoneName(zoneName);
        z.setSortOrder(sortOrder);
        z.setDescription(description);
        if (z.getStatus() == null) z.setStatus("ACTIVE");
        zoneRepo.save(z);
        ra.addFlashAttribute("success", "价格专区已保存：" + zoneName);
        return "redirect:/merchant/price-zones";
    }

    @PostMapping("/toggle/{id}")
    public String toggle(@PathVariable Long id, RedirectAttributes ra) {
        zoneRepo.findById(id).ifPresent(z -> {
            z.setStatus("ACTIVE".equals(z.getStatus()) ? "DISABLED" : "ACTIVE");
            zoneRepo.save(z);
        });
        ra.addFlashAttribute("success", "专区状态已切换");
        return "redirect:/merchant/price-zones";
    }
}
