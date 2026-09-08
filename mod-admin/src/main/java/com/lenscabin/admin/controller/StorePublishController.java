package com.lenscabin.admin.controller;

import com.lenscabin.admin.config.SessionUtils;
import com.lenscabin.common.entity.PlatformAccount;
import com.lenscabin.common.entity.VideoPublishTask;
import com.lenscabin.saas.service.MultiPlatformPublisherService;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.util.List;
import java.util.Map;

/**
 * 门店后台 — 分发管理（多平台内容分发，2026-08-06 reasonix）
 */
@Controller
@RequestMapping("/admin/store/publish")
public class StorePublishController {

    private final MultiPlatformPublisherService publisherService;

    public StorePublishController(MultiPlatformPublisherService publisherService) {
        this.publisherService = publisherService;
    }

    @GetMapping({"", "/"})
    public String index(@RequestParam(required = false) String platform, Model model) {
        Long storeId = SessionUtils.currentStoreId();
        List<VideoPublishTask> tasks = publisherService.getTasks(storeId, platform);
        Map<String, Object> stats = publisherService.getStats(storeId);
        List<PlatformAccount> accounts = publisherService.getAccounts(storeId);
        model.addAttribute("tasks", tasks);
        model.addAttribute("stats", stats);
        model.addAttribute("accounts", accounts);
        model.addAttribute("platformNames", MultiPlatformPublisherService.getPlatformNames());
        model.addAttribute("platform", platform);
        model.addAttribute("storeId", storeId);
        model.addAttribute("pageTitle", "分发管理");
        return "admin/publish/index";
    }

    @PostMapping("/publish")
    public String publish(@RequestParam String platform,
                          @RequestParam String title,
                          @RequestParam(required = false) String description,
                          @RequestParam(required = false) String videoUrl,
                          RedirectAttributes ra) {
        Long storeId = SessionUtils.currentStoreId();
        VideoPublishTask task = new VideoPublishTask();
        task.setStoreId(storeId);
        task.setPlatform(platform);
        task.setContentTitle(title);
        task.setDescription(description);
        task.setVideoUrl(videoUrl);
        task.setContentId(0L);
        try {
            publisherService.publish(task);
            ra.addFlashAttribute("success", "已提交分发任务：" + title);
        } catch (Exception e) {
            ra.addFlashAttribute("error", "分发失败：" + e.getMessage());
        }
        return "redirect:/admin/store/publish";
    }

    @PostMapping("/retry/{id}")
    public String retry(@PathVariable Long id, RedirectAttributes ra) {
        publisherService.retryTask(id);
        ra.addFlashAttribute("success", "已重试任务 " + id);
        return "redirect:/admin/store/publish";
    }

    @PostMapping("/cancel/{id}")
    public String cancel(@PathVariable Long id, RedirectAttributes ra) {
        publisherService.cancelTask(id);
        ra.addFlashAttribute("success", "已取消任务 " + id);
        return "redirect:/admin/store/publish";
    }
}
