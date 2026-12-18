package com.lenscabin.admin.controller;

import com.lenscabin.common.entity.VoiceCallBlacklist;
import com.lenscabin.common.entity.VoiceCallTask;
import com.lenscabin.saas.service.VoiceCallTaskService;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import com.lenscabin.common.util.ListStats;

/**
 * 外呼管理 Controller
 *
 * 任务列表、手动重试、黑名单管理、创建外呼任务
 */
@Controller
@RequestMapping("/admin/voice")
public class VoiceAdminController {

    private final VoiceCallTaskService taskService;

    public VoiceAdminController(VoiceCallTaskService taskService) {
        this.taskService = taskService;
    }

    /**
     * 外呼管理首页
     */
    @GetMapping
    public String index(@RequestParam(defaultValue = "1") Long storeId,
                        @RequestParam(defaultValue = "") String status,
                        Model model) {
        List<VoiceCallTask> tasks = taskService.getTasks(storeId, status.isBlank() ? null : status);
        List<VoiceCallBlacklist> blacklists = taskService.getBlacklists(storeId);
        long pendingCount = taskService.getPendingCount(storeId);
        long failedCount = taskService.getFailedCount(storeId);

        model.addAttribute("tasks", tasks);
        model.addAttribute("blacklists", blacklists);
        model.addAttribute("storeId", storeId);
        model.addAttribute("status", status);
        model.addAttribute("pendingCount", pendingCount);
        model.addAttribute("failedCount", failedCount);
        // 指标卡（2026-12-17 列表页标准块）：全量任务 + 黑名单
        long successCount = tasks.stream().filter(t -> "SUCCESS".equals(t.getStatus())).count();
        model.addAttribute("stats", ListStats.of(
                ListStats.stat("总任务数", tasks.size(), "accent"),
                ListStats.stat("待处理", pendingCount, pendingCount > 0 ? "warn" : ""),
                ListStats.stat("呼叫成功", successCount, "ok"),
                ListStats.stat("呼叫失败", failedCount, failedCount > 0 ? "danger" : ""),
                ListStats.stat("黑名单", blacklists.size())
        ));
        model.addAttribute("pageTitle", "外呼管理");
        return "admin/voice/index";
    }

    /**
     * 创建外呼任务
     */
    @PostMapping("/create")
    public String createTask(@RequestParam Long storeId,
                             @RequestParam String phone,
                             @RequestParam(required = false) String ttsParams,
                             @RequestParam(defaultValue = "notice") String scene,
                             @RequestParam(required = false) String orderNo,
                             RedirectAttributes ra) {
        if (phone == null || phone.isBlank()) {
            ra.addFlashAttribute("error", "手机号不能为空");
            return "redirect:/admin/voice?storeId=" + storeId;
        }
        taskService.createTask(storeId, phone,
                ttsParams != null ? ttsParams : "{}",
                scene, orderNo);
        ra.addFlashAttribute("success", "外呼任务已创建");
        return "redirect:/admin/voice?storeId=" + storeId;
    }

    /**
     * 手动重试任务
     */
    @PostMapping("/retry/{taskId}")
    public String retryTask(@PathVariable Long taskId,
                            @RequestParam(defaultValue = "1") Long storeId,
                            RedirectAttributes ra) {
        VoiceCallTask task = taskService.retryTask(taskId);
        if (task == null) {
            ra.addFlashAttribute("error", "任务不存在");
        } else {
            ra.addFlashAttribute("success", "任务已重新入队");
        }
        return "redirect:/admin/voice?storeId=" + storeId;
    }

    /**
     * 取消任务
     */
    @PostMapping("/cancel/{taskId}")
    public String cancelTask(@PathVariable Long taskId,
                             @RequestParam(defaultValue = "1") Long storeId,
                             RedirectAttributes ra) {
        taskService.cancelTask(taskId);
        ra.addFlashAttribute("success", "任务已取消");
        return "redirect:/admin/voice?storeId=" + storeId;
    }

    /**
     * 入队待处理任务
     */
    @PostMapping("/enqueue")
    public String enqueueTasks(@RequestParam(defaultValue = "1") Long storeId,
                               RedirectAttributes ra) {
        int count = taskService.enqueuePending();
        ra.addFlashAttribute("success", "已入队 " + count + " 个任务");
        return "redirect:/admin/voice?storeId=" + storeId;
    }

    // ====== 黑名单管理 ======

    /**
     * 添加黑名单
     */
    @PostMapping("/blacklist/add")
    public String addBlacklist(@RequestParam Long storeId,
                               @RequestParam String phone,
                               @RequestParam(defaultValue = "MANUAL") String reason,
                               @RequestParam(required = false) String remark,
                               RedirectAttributes ra) {
        VoiceCallBlacklist bl = taskService.addBlacklist(storeId, phone, reason, remark);
        if (bl != null) {
            ra.addFlashAttribute("success", "已加入黑名单: " + phone);
        } else {
            ra.addFlashAttribute("error", "该号码已在黑名单中");
        }
        return "redirect:/admin/voice?storeId=" + storeId;
    }

    /**
     * 移除黑名单
     */
    @PostMapping("/blacklist/remove")
    public String removeBlacklist(@RequestParam Long storeId,
                                  @RequestParam String phone,
                                  RedirectAttributes ra) {
        taskService.removeBlacklist(storeId, phone);
        ra.addFlashAttribute("success", "已移出黑名单: " + phone);
        return "redirect:/admin/voice?storeId=" + storeId;
    }
}
