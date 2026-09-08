package com.lenscabin.merchant.controller;

import com.lenscabin.common.entity.StoreContent;
import com.lenscabin.common.repository.StoreContentRepository;
import com.lenscabin.merchant.config.MerchantSessionUtils;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.util.List;

/** 门店后台 — 内容列表 */
@Controller
@RequestMapping("/merchant/contents")
public class MerchantContentController {

    private final StoreContentRepository contentRepo;

    public MerchantContentController(StoreContentRepository contentRepo) {
        this.contentRepo = contentRepo;
    }

    @GetMapping({"", "/"})
    public String list(Model model) {
        Long storeId = MerchantSessionUtils.currentStoreId();
        model.addAttribute("contents", storeId != null ? contentRepo.findByStoreIdOrderByCreatedAtDesc(storeId) : List.of());
        model.addAttribute("pageTitle", "内容列表");
        return "contents";
    }

    @PostMapping("/save")
    public String save(@RequestParam(required = false) Long id,
                       @RequestParam String title,
                       @RequestParam(defaultValue = "ARTICLE") String contentType,
                       @RequestParam(required = false) String summary,
                       @RequestParam(required = false) String content,
                       @RequestParam(defaultValue = "DRAFT") String status,
                       RedirectAttributes ra) {
        Long storeId = MerchantSessionUtils.currentStoreId();
        StoreContent c = id != null ? contentRepo.findById(id).orElse(new StoreContent()) : new StoreContent();
        c.setStoreId(storeId);
        c.setTitle(title);
        c.setContentType(contentType);
        c.setSummary(summary);
        c.setContent(content);
        c.setStatus(status);
        contentRepo.save(c);
        ra.addFlashAttribute("success", "内容已保存：" + title);
        return "redirect:/merchant/contents";
    }

    @PostMapping("/toggle/{id}")
    public String toggle(@PathVariable Long id, RedirectAttributes ra) {
        contentRepo.findById(id).ifPresent(c -> {
            c.setStatus("PUBLISHED".equals(c.getStatus()) ? "DRAFT" : "PUBLISHED");
            contentRepo.save(c);
        });
        ra.addFlashAttribute("success", "内容状态已切换");
        return "redirect:/merchant/contents";
    }
}
