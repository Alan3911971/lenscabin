package com.lenscabin.merchant.controller;

import com.lenscabin.common.entity.FaceRecommend;
import com.lenscabin.common.repository.FaceRecommendRepository;
import com.lenscabin.merchant.config.MerchantSessionUtils;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.util.List;

/** 门店后台 — 脸型推荐配置 */
@Controller
@RequestMapping("/merchant/face-recommends")
public class MerchantFaceRecommendController {

    private final FaceRecommendRepository recommendRepo;

    public MerchantFaceRecommendController(FaceRecommendRepository recommendRepo) {
        this.recommendRepo = recommendRepo;
    }

    @GetMapping({"", "/"})
    public String list(Model model) {
        Long storeId = MerchantSessionUtils.currentStoreId();
        model.addAttribute("recommends", storeId != null ? recommendRepo.findByStoreIdOrderByCreatedAtDesc(storeId) : List.of());
        model.addAttribute("pageTitle", "脸型推荐");
        return "face-recommends";
    }

    @PostMapping("/save")
    public String save(@RequestParam(required = false) Long id,
                       @RequestParam String faceType,
                       @RequestParam String frameType,
                       @RequestParam String title,
                       @RequestParam(required = false) String description,
                       RedirectAttributes ra) {
        Long storeId = MerchantSessionUtils.currentStoreId();
        FaceRecommend f = id != null ? recommendRepo.findById(id).orElse(new FaceRecommend()) : new FaceRecommend();
        f.setStoreId(storeId);
        f.setFaceType(faceType);
        f.setFrameType(frameType);
        f.setTitle(title);
        f.setDescription(description);
        recommendRepo.save(f);
        ra.addFlashAttribute("success", "推荐配置已保存：" + title);
        return "redirect:/merchant/face-recommends";
    }

    @PostMapping("/toggle/{id}")
    public String toggle(@PathVariable Long id, RedirectAttributes ra) {
        recommendRepo.findById(id).ifPresent(f -> {
            f.setStatus("ACTIVE".equals(f.getStatus()) ? "DISABLED" : "ACTIVE");
            recommendRepo.save(f);
        });
        ra.addFlashAttribute("success", "推荐状态已切换");
        return "redirect:/merchant/face-recommends";
    }
}
