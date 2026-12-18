package com.lenscabin.merchant.controller;

import com.lenscabin.common.entity.FaceRecommend;
import com.lenscabin.common.repository.FaceRecommendRepository;
import com.lenscabin.common.util.ListStats;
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
        List<FaceRecommend> recommends = storeId != null ? recommendRepo.findByStoreIdOrderByCreatedAtDesc(storeId) : List.of();
        model.addAttribute("recommends", recommends);
        model.addAttribute("pageTitle", "脸型推荐");
        // 指标卡（2026-12-17 列表页标准块）：口径为全量推荐配置，不受页面筛选影响
        long active = recommends.stream().filter(f -> "ACTIVE".equals(f.getStatus())).count();
        long disabled = recommends.size() - active;
        long faceTypes = recommends.stream().map(FaceRecommend::getFaceType)
                .filter(java.util.Objects::nonNull).distinct().count();
        model.addAttribute("stats", ListStats.of(
                ListStats.stat("推荐配置总数", recommends.size()),
                ListStats.stat("生效中", active, "ok"),
                ListStats.stat("已停用", disabled, "warn"),
                ListStats.stat("覆盖脸型", faceTypes, "accent")
        ));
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
