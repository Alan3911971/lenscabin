package com.lenscabin.admin.controller;

import com.lenscabin.admin.config.SessionUtils;
import com.lenscabin.common.entity.AiPublishTask;
import com.lenscabin.common.entity.PlatformAccount;
import com.lenscabin.common.entity.VideoPublishTask;
import com.lenscabin.common.repository.AiPublishTaskRepository;
import com.lenscabin.saas.service.MultiPlatformPublisherService;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 门店后台 — 分发管理（多平台内容分发，2026-08-06 reasonix）
 *
 * 任务台账合并两条发布链路：内容分发（lc_video_publish_task）与
 * AI 创作流水线（lc_ai_publish_task），避免页面只读空表显示 0 条。
 */
@Controller
@RequestMapping("/admin/store/publish")
public class StorePublishController {

    private final MultiPlatformPublisherService publisherService;
    private final AiPublishTaskRepository aiTaskRepo;

    public StorePublishController(MultiPlatformPublisherService publisherService,
                                  AiPublishTaskRepository aiTaskRepo) {
        this.publisherService = publisherService;
        this.aiTaskRepo = aiTaskRepo;
    }

    @GetMapping({"", "/"})
    public String index(@RequestParam(required = false) String platform,
                        @RequestParam(defaultValue = "main") String scope,
                        @RequestParam(defaultValue = "1") int page,
                        Model model) {
        Long storeId = SessionUtils.currentStoreIdOrDefault();
        List<Map<String, Object>> rows = new ArrayList<>();

        for (VideoPublishTask t : publisherService.getTasks(storeId, platform)) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("source", "VIDEO");
            m.put("id", t.getId());
            m.put("contentTitle", t.getContentTitle());
            m.put("platform", t.getPlatform());
            m.put("status", t.getStatus());
            m.put("result", displayResult(t.getStatus(), t.getErrorMessage(), t.getPlatform()));
            m.put("createdAt", t.getCreatedAt());
            m.put("videoUrl", t.getPlatformUrl() != null ? t.getPlatformUrl() : t.getVideoUrl());
            rows.add(m);
        }

        for (AiPublishTask t : aiTaskRepo.findByStoreIdOrderByIdDesc(storeId)) {
            if (platform != null && !platform.isBlank() && !platform.equals(t.getPlatform())) continue;
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("source", "AI");
            m.put("id", t.getId());
            m.put("contentTitle", t.getTitle());
            m.put("platform", t.getPlatform());
            m.put("status", t.getStatus());
            m.put("result", displayResult(t.getStatus(), t.getResult(), t.getPlatform()));
            m.put("createdAt", t.getCreatedAt());
            m.put("videoUrl", t.getVideoUrl());
            rows.add(m);
        }

        rows.sort((a, b) -> {
            LocalDateTime x = (LocalDateTime) a.get("createdAt");
            LocalDateTime y = (LocalDateTime) b.get("createdAt");
            if (x == null && y == null) return 0;
            if (x == null) return 1;
            if (y == null) return -1;
            return y.compareTo(x);
        });

        List<PlatformAccount> accounts = publisherService.getAccounts(storeId).stream()
                .filter(a -> isSupportedPlatform(a.getPlatform()))
                .toList();

        int beforeScope = rows.size();
        if (!"all".equals(scope)) {
            rows.removeIf(r -> !isMainChannel(r.get("platform")));
        }
        int hiddenCount = beforeScope - rows.size();

        int pageSize = 20;
        int total = rows.size();
        int totalPages = Math.max(1, (total + pageSize - 1) / pageSize);
        int currentPage = Math.min(Math.max(page, 1), totalPages);
        int from = Math.min((currentPage - 1) * pageSize, total);
        int to = Math.min(from + pageSize, total);

        model.addAttribute("tasks", rows.subList(from, to));
        model.addAttribute("tasksTotal", total);
        model.addAttribute("hiddenCount", hiddenCount);
        model.addAttribute("scope", scope);
        model.addAttribute("page", currentPage);
        model.addAttribute("totalPages", totalPages);
        model.addAttribute("stats", publishStats(rows));
        model.addAttribute("accounts", accounts);
        model.addAttribute("accountTotal", accounts.size());
        model.addAttribute("accountConfigured", (int) accounts.stream().filter(a -> a.getAccessToken() != null && !a.getAccessToken().isBlank()).count());
        model.addAttribute("platformNames", MultiPlatformPublisherService.getPlatformNames());
        model.addAttribute("platform", platform);
        model.addAttribute("storeId", storeId);
        model.addAttribute("publishActionBase", "/admin/store/publish");
        model.addAttribute("pageTitle", "分发管理");
        return "admin/publish/index";
    }

    /** 台账默认只展示系统已支持的发布渠道，历史测试平台可在“全部记录”中查看 */
    private boolean isMainChannel(Object platform) {
        if (platform == null) return false;
        String p = String.valueOf(platform);
        return MultiPlatformPublisherService.getPlatformNames().containsKey(p)
                || MultiPlatformPublisherService.getPlatformNames().containsValue(p)
                || "CHANNELS".equals(p) || "视频号".equals(p);
    }

    /** 分发页只展示系统已支持的发布渠道；历史未支持平台的账号保留在库中但不占界面 */
    private boolean isSupportedPlatform(String platform) {
        if (platform == null) return false;
        return MultiPlatformPublisherService.getPlatformNames().containsKey(platform)
                || "CHANNELS".equals(platform);
    }

    /** 对外只展示可读的结果，不把内部清理/调试日志直接暴露给用户 */
    private String displayResult(String status, String raw, String platform) {
        if ("SKIPPED".equals(status)) return isMainChannel(platform) ? "账号未授权" : "平台未支持";
        if ("FAILED".equals(status)) return raw != null && !raw.isBlank() ? raw : "发布失败";
        return "—";
    }

    /** 任务台账统计：总分发、已发布、已跳过、失败 */
    private Map<String, Object> publishStats(List<Map<String, Object>> rows) {
        int published = 0, skipped = 0, failed = 0;
        for (Map<String, Object> row : rows) {
            String status = String.valueOf(row.get("status"));
            if ("PUBLISHED".equals(status) || "SUCCESS".equals(status)) published++;
            else if ("SKIPPED".equals(status)) skipped++;
            else if ("FAILED".equals(status)) failed++;
        }
        Map<String, Object> stats = new LinkedHashMap<>();
        stats.put("total", rows.size());
        stats.put("published", published);
        stats.put("skipped", skipped);
        stats.put("failed", failed);
        return stats;
    }

    @PostMapping("/account/save")
    public String saveAccount(@RequestParam String platform,
                              @RequestParam(required = false) String accountName,
                              @RequestParam(required = false) String appId,
                              @RequestParam(required = false) String appSecret,
                              @RequestParam(required = false) String accessToken,
                              @RequestParam(defaultValue = "10") int dailyLimit,
                              RedirectAttributes ra) {
        Long storeId = SessionUtils.currentStoreIdOrDefault();
        PlatformAccount account = new PlatformAccount();
        account.setStoreId(storeId);
        account.setPlatform(platform);
        account.setAccountName(accountName);
        account.setAppId(appId);
        account.setAppSecret(appSecret);
        account.setAccessToken(accessToken);
        account.setDailyLimit(dailyLimit);
        account.setStatus("ACTIVE");
        publisherService.saveAccount(account);
        ra.addFlashAttribute("success", "平台账号配置已保存");
        return "redirect:/admin/store/publish";
    }

    @PostMapping("/account/delete/{id}")
    public String deleteAccount(@PathVariable Long id, RedirectAttributes ra) {
        publisherService.deleteAccount(id);
        ra.addFlashAttribute("success", "平台账号已删除");
        return "redirect:/admin/store/publish";
    }

    @PostMapping("/publish")
    public String publish(@RequestParam String platform,
                          @RequestParam String title,
                          @RequestParam(required = false) String description,
                          @RequestParam(required = false) String videoUrl,
                          RedirectAttributes ra) {
        Long storeId = SessionUtils.currentStoreIdOrDefault();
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
