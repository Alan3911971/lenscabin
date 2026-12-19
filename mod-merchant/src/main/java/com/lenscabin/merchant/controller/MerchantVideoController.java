package com.lenscabin.merchant.controller;

import com.lenscabin.common.entity.VideoPublishTask;
import com.lenscabin.common.repository.VideoPublishTaskRepository;
import com.lenscabin.common.util.ListStats;
import com.lenscabin.merchant.config.MerchantSessionUtils;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.util.List;

/** 门店后台 — 视频列表 */
@Controller
@RequestMapping("/merchant/videos")
public class MerchantVideoController {

    private final VideoPublishTaskRepository videoRepo;

    public MerchantVideoController(VideoPublishTaskRepository videoRepo) {
        this.videoRepo = videoRepo;
    }

    @GetMapping({"", "/"})
    public String list(Model model) {
        Long storeId = MerchantSessionUtils.currentStoreId();
        List<VideoPublishTask> videos = storeId != null ? videoRepo.findByStoreIdOrderByCreatedAtDesc(storeId) : List.of();
        model.addAttribute("videos", videos);
        // 指标卡统计口径：本店全量视频发布任务
        long published = videos.stream()
                .filter(v -> "SUCCESS".equals(v.getStatus()) || "PUBLISHED".equals(v.getStatus())).count();
        long publishing = videos.stream().filter(v -> "PUBLISHING".equals(v.getStatus())).count();
        long draft = videos.stream()
                .filter(v -> v.getStatus() == null || "PENDING".equals(v.getStatus())
                        || "DRAFT".equals(v.getStatus()) || "SCHEDULED".equals(v.getStatus())).count();
        long failed = videos.stream().filter(v -> "FAILED".equals(v.getStatus())).count();
        model.addAttribute("stats", ListStats.of(
                ListStats.stat("视频总数", videos.size()),
                ListStats.stat("发布成功", published, "ok"),
                ListStats.stat("发布中", publishing, "accent"),
                ListStats.stat("待发布", draft, "warn"),
                ListStats.stat("发布失败", failed, "danger")
        ));
        model.addAttribute("pageTitle", "视频列表");
        return "videos";
    }

    @PostMapping("/save")
    public String save(@RequestParam(required = false) Long id,
                       @RequestParam String contentTitle,
                       @RequestParam(defaultValue = "抖音") String platform,
                       @RequestParam(required = false) String videoUrl,
                       @RequestParam(required = false) String description,
                       RedirectAttributes ra) {
        Long storeId = MerchantSessionUtils.currentStoreId();
        VideoPublishTask v = id != null ? videoRepo.findById(id).orElse(new VideoPublishTask()) : new VideoPublishTask();
        v.setStoreId(storeId);
        v.setContentTitle(contentTitle);
        v.setPlatform(platform);
        v.setVideoUrl(videoUrl);
        v.setDescription(description);
        if (v.getStatus() == null) v.setStatus("DRAFT");
        videoRepo.save(v);
        ra.addFlashAttribute("success", "视频已添加：" + contentTitle);
        return "redirect:/merchant/videos";
    }
}
