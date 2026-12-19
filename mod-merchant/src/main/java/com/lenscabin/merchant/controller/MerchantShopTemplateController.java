package com.lenscabin.merchant.controller;

import com.lenscabin.common.entity.ShopTemplate;
import com.lenscabin.common.repository.ShopTemplateRepository;
import com.lenscabin.common.util.ListStats;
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
        List<ShopTemplate> templates = storeId != null ? templateRepo.findByStoreIdOrderByCreatedAtDesc(storeId) : List.of();
        model.addAttribute("templates", templates);
        // 指标卡统计口径：本店全量模板（页面无筛选，天然全量）
        long activeCount = templates.stream().filter(t -> "ACTIVE".equals(t.getStatus())).count();
        long draftCount = templates.stream().filter(t -> !"ACTIVE".equals(t.getStatus())).count();
        long typeCount = templates.stream()
                .map(ShopTemplate::getTemplateType)
                .filter(t -> t != null && !t.isBlank())
                .distinct().count();
        model.addAttribute("stats", ListStats.of(
                ListStats.stat("模板总数", templates.size()),
                ListStats.stat("已启用", activeCount, "ok"),
                ListStats.stat("未启用", draftCount, "warn"),
                ListStats.stat("模板类型", typeCount + " 类", "accent")
        ));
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
