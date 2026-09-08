package com.lenscabin.admin.controller;

import com.lenscabin.admin.config.SessionUtils;
import com.lenscabin.saas.service.VoiceCallTaskService;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

/**
 * 门店后台 — 外呼管理（2026-08-06 reasonix）
 */
@Controller
@RequestMapping("/admin/store/voice")
public class StoreVoiceController {

    private final VoiceCallTaskService voiceService;

    public StoreVoiceController(VoiceCallTaskService voiceService) {
        this.voiceService = voiceService;
    }

    @GetMapping({"", "/"})
    public String index(@RequestParam(required = false) String status, Model model) {
        Long storeId = SessionUtils.currentStoreId();
        model.addAttribute("tasks", voiceService.getTasks(storeId, status));
        model.addAttribute("pendingCount", voiceService.getPendingCount(storeId));
        model.addAttribute("failedCount", voiceService.getFailedCount(storeId));
        model.addAttribute("blacklists", voiceService.getBlacklists(storeId));
        model.addAttribute("status", status);
        model.addAttribute("storeId", storeId);
        model.addAttribute("pageTitle", "外呼");
        return "admin/voice/index";
    }

    @PostMapping("/retry/{id}")
    public String retry(@PathVariable Long id, RedirectAttributes ra) {
        voiceService.retryTask(id);
        ra.addFlashAttribute("success", "已重试任务 " + id);
        return "redirect:/admin/store/voice";
    }

    @PostMapping("/cancel/{id}")
    public String cancel(@PathVariable Long id, RedirectAttributes ra) {
        voiceService.cancelTask(id);
        ra.addFlashAttribute("success", "已取消任务 " + id);
        return "redirect:/admin/store/voice";
    }

    @PostMapping("/blacklist/{phone}")
    public String addBlacklist(@PathVariable String phone, RedirectAttributes ra) {
        Long storeId = SessionUtils.currentStoreId();
        voiceService.addBlacklist(storeId, phone, "MANUAL", null);
        ra.addFlashAttribute("success", "已加入黑名单：" + phone);
        return "redirect:/admin/store/voice";
    }
}
