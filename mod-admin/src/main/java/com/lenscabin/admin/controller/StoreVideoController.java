package com.lenscabin.admin.controller;

import com.lenscabin.admin.config.SessionUtils;
import com.lenscabin.common.entity.VideoPublishTask;
import com.lenscabin.common.repository.VideoPublishTaskRepository;
import com.lenscabin.common.util.ListStats;
import java.util.List;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

/**
 * 门店后台 — 种草短视频（2026-08-06 reasonix）
 */
@Controller
@RequestMapping("/admin/store/video")
public class StoreVideoController {

    private final VideoPublishTaskRepository videoTaskRepo;

    public StoreVideoController(VideoPublishTaskRepository videoTaskRepo) {
        this.videoTaskRepo = videoTaskRepo;
    }

    @GetMapping({"", "/"})
    public String list(Model model) {
        Long storeId = SessionUtils.currentStoreId();
        List<VideoPublishTask> videos = videoTaskRepo.findByStoreIdOrderByCreatedAtDesc(storeId);
        long success = videos.stream().filter(v -> "SUCCESS".equals(v.getStatus())).count();
        long failed = videos.stream().filter(v -> "FAILED".equals(v.getStatus())).count();
        model.addAttribute("videos", videos);
        model.addAttribute("stats", ListStats.of(
                ListStats.stat("视频总数", videos.size(), "accent"),
                ListStats.stat("生成成功", success, "ok"),
                ListStats.stat("生成中", videos.size() - success - failed, ""),
                ListStats.stat("失败", failed, "danger")
        ));
        model.addAttribute("pageTitle", "种草短视频");
        return "admin/store/video/list";
    }

    @PostMapping("/delete/{id}")
    public String delete(@PathVariable Long id, RedirectAttributes ra) {
        videoTaskRepo.deleteById(id);
        ra.addFlashAttribute("success", "已删除");
        return "redirect:/admin/store/video";
    }
}
