package com.lenscabin.merchant.controller;

import com.lenscabin.common.entity.StoreDecoration;
import com.lenscabin.common.repository.StoreDecorationRepository;
import com.lenscabin.merchant.config.MerchantSessionUtils;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.util.List;

/** 门店后台 — 页面装修 */
@Controller
@RequestMapping("/merchant/decorations")
public class MerchantDecorationController {

    private final StoreDecorationRepository decorationRepo;

    public MerchantDecorationController(StoreDecorationRepository decorationRepo) {
        this.decorationRepo = decorationRepo;
    }

    @GetMapping({"", "/"})
    public String list(Model model) {
        Long storeId = MerchantSessionUtils.currentStoreId();
        model.addAttribute("decorations", storeId != null ? decorationRepo.findByStoreIdOrderByCreatedAtDesc(storeId) : List.of());
        model.addAttribute("pageTitle", "页面装修");
        return "decorations";
    }

    @PostMapping("/save")
    public String save(@RequestParam(required = false) Long id,
                       @RequestParam String templateName,
                       @RequestParam(required = false) String layoutConfig,
                       @RequestParam(defaultValue = "#2563EB") String primaryColor,
                       @RequestParam(required = false) String bannerImage,
                       RedirectAttributes ra) {
        Long storeId = MerchantSessionUtils.currentStoreId();
        StoreDecoration d = id != null ? decorationRepo.findById(id).orElse(new StoreDecoration()) : new StoreDecoration();
        d.setStoreId(storeId);
        d.setTemplateName(templateName);
        d.setLayoutConfig(layoutConfig);
        d.setPrimaryColor(primaryColor);
        d.setBannerImage(bannerImage);
        if (d.getStatus() == null) d.setStatus("DRAFT");
        decorationRepo.save(d);
        ra.addFlashAttribute("success", "装修方案已保存：" + templateName);
        return "redirect:/merchant/decorations";
    }

    @PostMapping("/publish/{id}")
    public String publish(@PathVariable Long id, RedirectAttributes ra) {
        decorationRepo.findById(id).ifPresent(d -> {
            d.setStatus("PUBLISHED");
            decorationRepo.save(d);
        });
        ra.addFlashAttribute("success", "装修方案已发布");
        return "redirect:/merchant/decorations";
    }
}
