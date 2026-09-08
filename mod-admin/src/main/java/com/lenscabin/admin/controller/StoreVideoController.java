package com.lenscabin.admin.controller;

import com.lenscabin.admin.config.SessionUtils;
import com.lenscabin.common.repository.VideoPublishTaskRepository;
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
        model.addAttribute("videos", videoTaskRepo.findByStoreIdOrderByCreatedAtDesc(storeId));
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
