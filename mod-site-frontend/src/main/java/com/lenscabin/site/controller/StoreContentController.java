package com.lenscabin.site.controller;

import com.lenscabin.common.entity.StoreContent;
import com.lenscabin.saas.filter.TenantFilter;
import com.lenscabin.saas.service.StoreFrontService;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;

import java.util.List;

@Controller
@RequestMapping("/store-content")
public class StoreContentController {

    private final StoreFrontService storeFrontService;

    public StoreContentController(StoreFrontService storeFrontService) {
        this.storeFrontService = storeFrontService;
    }

    @GetMapping
    public String list(Model model) {
        Long storeId = TenantFilter.getCurrentStoreId();
        List<StoreContent> contents = storeFrontService.getPublishedContent(storeId);
        model.addAttribute("contents", contents);
        model.addAttribute("site", TenantFilter.getCurrentSite());
        return "site/store-content-list";
    }

    @GetMapping("/{id}")
    public String detail(@PathVariable Long id, Model model) {
        StoreContent content = storeFrontService.getContentById(id);
        if (content == null || !"PUBLISHED".equals(content.getStatus())) {
            return "redirect:/store-content";
        }
        Long storeId = TenantFilter.getCurrentStoreId();
        if (content.getStoreId() != null && !content.getStoreId().equals(storeId)) {
            return "redirect:/store-content";
        }
        model.addAttribute("content", content);
        model.addAttribute("site", TenantFilter.getCurrentSite());
        return "site/store-content-detail";
    }
}
