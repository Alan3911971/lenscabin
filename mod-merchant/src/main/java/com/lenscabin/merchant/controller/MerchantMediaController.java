package com.lenscabin.merchant.controller;

import com.lenscabin.common.entity.StoreMedia;
import com.lenscabin.common.repository.StoreMediaRepository;
import com.lenscabin.merchant.config.MerchantSessionUtils;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.util.List;

/** 门店后台 — 图片空间 */
@Controller
@RequestMapping("/merchant/media")
public class MerchantMediaController {

    private final StoreMediaRepository mediaRepo;

    public MerchantMediaController(StoreMediaRepository mediaRepo) {
        this.mediaRepo = mediaRepo;
    }

    @GetMapping({"", "/"})
    public String list(Model model) {
        Long storeId = MerchantSessionUtils.currentStoreId();
        model.addAttribute("media", storeId != null ? mediaRepo.findByStoreIdOrderByCreatedAtDesc(storeId) : List.of());
        model.addAttribute("pageTitle", "图片空间");
        return "media";
    }

    @PostMapping("/save")
    public String save(@RequestParam(required = false) Long id,
                       @RequestParam String name,
                       @RequestParam(required = false) String url,
                       @RequestParam(defaultValue = "IMAGE") String mediaType,
                       RedirectAttributes ra) {
        Long storeId = MerchantSessionUtils.currentStoreId();
        StoreMedia m = id != null ? mediaRepo.findById(id).orElse(new StoreMedia()) : new StoreMedia();
        m.setStoreId(storeId);
        m.setName(name);
        m.setUrl(url);
        m.setMediaType(mediaType);
        mediaRepo.save(m);
        ra.addFlashAttribute("success", "素材已添加：" + name);
        return "redirect:/merchant/media";
    }
}
