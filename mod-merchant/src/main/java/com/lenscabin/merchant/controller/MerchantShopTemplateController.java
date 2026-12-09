package com.lenscabin.merchant.controller;

import com.lenscabin.common.entity.ShopTemplate;
import com.lenscabin.common.repository.ShopTemplateRepository;
import com.lenscabin.merchant.config.MerchantSessionUtils;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.util.List;

/** 门店后台 — 工厂店模板 */
@Controller
@RequestMapping("/merchant/shop-templates")
public class MerchantShopTemplateController {

    private final ShopTemplateRepository templateRepo;

    public MerchantShopTemplateController(ShopTemplateRepository templateRepo) {
        this.templateRepo = templateRepo;
    }

    @GetMapping({"", "/"})
    public String list(Model model) {
        Long storeId = MerchantSessionUtils.currentStoreId();
        model.addAttribute("templates", storeId != null ? templateRepo.findByStoreIdOrderByCreatedAtDesc(storeId) : List.of());
        model.addAttribute("pageTitle", "工厂店模板");
        return "shop-templates";
    }

    @PostMapping("/save")
    public String save(@RequestParam(required = false) Long id,
                       @RequestParam String name,
                       @RequestParam(defaultValue = "HOME") String templateType,
                       @RequestParam(required = false) String htmlContent,
                       RedirectAttributes ra) {
        Long storeId = MerchantSessionUtils.currentStoreId();
        ShopTemplate t = id != null ? templateRepo.findById(id).orElse(new ShopTemplate()) : new ShopTemplate();
        t.setStoreId(storeId);
        t.setName(name);
        t.setTemplateType(templateType);
        t.setHtmlContent(htmlContent);
        if (t.getStatus() == null) t.setStatus("DRAFT");
        templateRepo.save(t);
        ra.addFlashAttribute("success", "模板已保存：" + name);
        return "redirect:/merchant/shop-templates";
    }

    @PostMapping("/toggle/{id}")
    public String toggle(@PathVariable Long id, RedirectAttributes ra) {
        templateRepo.findById(id).ifPresent(t -> {
            t.setStatus("ACTIVE".equals(t.getStatus()) ? "DRAFT" : "ACTIVE");
            templateRepo.save(t);
        });
        ra.addFlashAttribute("success", "模板状态已切换");
        return "redirect:/merchant/shop-templates";
    }
}
