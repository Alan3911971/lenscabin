package com.lenscabin.admin.controller;

import com.lenscabin.common.entity.*;
import com.lenscabin.common.repository.*;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 店铺装修 Controller
 */
@Controller
@RequestMapping("/admin/store/decoration")
public class StoreDecorationController {

    private final StoreDecorationRepository decorationRepo;
    private final StoreRepository storeRepository;

    public StoreDecorationController(StoreDecorationRepository decorationRepo,
                                     StoreRepository storeRepository) {
        this.decorationRepo = decorationRepo;
        this.storeRepository = storeRepository;
    }

    @GetMapping
    public String home(Model model) {
        List<Store> stores = storeRepository.findAll();
        List<StoreDecoration> decorations = decorationRepo.findAll();
        model.addAttribute("stores", stores);
        model.addAttribute("decorations", decorations);
        model.addAttribute("pageTitle", "店铺装修");
        return "admin/store/decoration-home";
    }

    @GetMapping("/edit/{storeId}")
    public String edit(@PathVariable Long storeId, Model model) {
        Store store = storeRepository.findById(storeId).orElse(null);
        List<StoreDecoration> templates = decorationRepo.findByStoreIdOrderByCreatedAtDesc(storeId);
        StoreDecoration current = templates.isEmpty() ? new StoreDecoration() : templates.get(0);
        model.addAttribute("store", store);
        model.addAttribute("decoration", current);
        model.addAttribute("templates", templates);
        model.addAttribute("pageTitle", "编辑装修");
        return "admin/store/decoration-edit";
    }

    @PostMapping("/save")
    public String save(@RequestParam Long storeId,
                       @RequestParam String templateName,
                       @RequestParam String primaryColor,
                       @RequestParam String secondaryColor,
                       @RequestParam String backgroundColor,
                       @RequestParam(required = false) String bannerImage,
                       @RequestParam(required = false) String logoImage,
                       @RequestParam(required = false) String homeModules,
                       @RequestParam String status,
                       RedirectAttributes ra) {
        StoreDecoration d = new StoreDecoration();
        d.setStoreId(storeId);
        d.setTemplateName(templateName);
        d.setPrimaryColor(primaryColor);
        d.setSecondaryColor(secondaryColor);
        d.setBackgroundColor(backgroundColor);
        d.setBannerImage(bannerImage);
        d.setLogoImage(logoImage);
        d.setHomeModules(homeModules);
        d.setStatus(status);
        if ("PUBLISHED".equals(status)) {
            d.setPublishedAt(LocalDateTime.now());
        }
        decorationRepo.save(d);
        ra.addFlashAttribute("success", "店铺装修保存成功");
        return "redirect:/admin/store/decoration/edit/" + storeId;
    }

    @PostMapping("/publish/{id}")
    public String publish(@PathVariable Long id, RedirectAttributes ra) {
        StoreDecoration d = decorationRepo.findById(id).orElse(null);
        if (d != null) {
            d.setStatus("PUBLISHED");
            d.setPublishedAt(LocalDateTime.now());
            decorationRepo.save(d);
        }
        ra.addFlashAttribute("success", "已发布");
        return "redirect:/admin/store/decoration/edit/" + (d != null ? d.getStoreId() : "");
    }

    @PostMapping("/delete/{id}")
    public String delete(@PathVariable Long id, RedirectAttributes ra) {
        StoreDecoration d = decorationRepo.findById(id).orElse(null);
        Long storeId = d != null ? d.getStoreId() : null;
        if (d != null) decorationRepo.delete(d);
        ra.addFlashAttribute("success", "模板已删除");
        return "redirect:/admin/store/decoration/edit/" + (storeId != null ? storeId : "");
    }
}