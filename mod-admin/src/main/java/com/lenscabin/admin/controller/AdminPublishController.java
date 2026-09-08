package com.lenscabin.admin.controller;

import com.lenscabin.common.entity.PlatformAccount;
import com.lenscabin.common.entity.StoreContent;
import com.lenscabin.common.entity.VideoPublishTask;
import com.lenscabin.common.repository.StoreContentRepository;
import com.lenscabin.saas.service.MultiPlatformPublisherService;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/**
 * 多平台分发管理 Controller
 *
 * 平台账号配置、分发任务管理、内容发布
 */
@Controller
@RequestMapping("/admin/publish")
public class AdminPublishController {

    private final MultiPlatformPublisherService publisherService;
    private final StoreContentRepository contentRepo;

    public AdminPublishController(MultiPlatformPublisherService publisherService,
                                  StoreContentRepository contentRepo) {
        this.publisherService = publisherService;
        this.contentRepo = contentRepo;
    }

    /**
     * 分发管理首页
     */
    @GetMapping
    public String index(@RequestParam(defaultValue = "1") Long storeId,
                        @RequestParam(required = false) String platform,
                        Model model) {
        List<VideoPublishTask> tasks = publisherService.getTasks(storeId, platform);
        List<PlatformAccount> accounts = publisherService.getAccounts(storeId);
        Map<String, Object> stats = publisherService.getStats(storeId);

        model.addAttribute("tasks", tasks);
        model.addAttribute("accounts", accounts);
        model.addAttribute("stats", stats);
        model.addAttribute("storeId", storeId);
        model.addAttribute("platform", platform);
        model.addAttribute("platformNames", MultiPlatformPublisherService.getPlatformNames());
        model.addAttribute("pageTitle", "分发管理");
        return "admin/publish/index";
    }

    // ====== 平台账号 ======

    /**
     * 保存平台账号配置
     */
    @PostMapping("/account/save")
    public String saveAccount(@RequestParam Long storeId,
                              @RequestParam String platform,
                              @RequestParam(required = false) String accountName,
                              @RequestParam(required = false) String appId,
                              @RequestParam(required = false) String appSecret,
                              @RequestParam(required = false) String accessToken,
                              @RequestParam(defaultValue = "10") int dailyLimit,
                              RedirectAttributes ra) {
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
        return "redirect:/admin/publish?storeId=" + storeId;
    }

    /**
     * 删除平台账号
     */
    @PostMapping("/account/delete/{id}")
    public String deleteAccount(@PathVariable Long id,
                                @RequestParam(defaultValue = "1") Long storeId,
                                RedirectAttributes ra) {
        publisherService.deleteAccount(id);
        ra.addFlashAttribute("success", "平台账号已删除");
        return "redirect:/admin/publish?storeId=" + storeId;
    }

    // ====== 分发任务 ======

    /**
     * 发布内容到平台
     */
    @PostMapping("/create")
    public String createTask(@RequestParam Long storeId,
                             @RequestParam Long contentId,
                             @RequestParam List<String> platforms,
                             @RequestParam(required = false) String description,
                             @RequestParam(required = false) String hashtags,
                             RedirectAttributes ra) {
        List<VideoPublishTask> tasks = publisherService.createBatch(storeId, contentId, platforms,
                null, null, description, hashtags);
        ra.addFlashAttribute("success", "已创建 " + tasks.size() + " 个分发任务");
        return "redirect:/admin/publish?storeId=" + storeId;
    }

    /**
     * 重试失败任务
     */
    @PostMapping("/retry/{taskId}")
    public String retryTask(@PathVariable Long taskId,
                            @RequestParam(defaultValue = "1") Long storeId,
                            RedirectAttributes ra) {
        publisherService.retryTask(taskId);
        ra.addFlashAttribute("success", "任务已重新发布");
        return "redirect:/admin/publish?storeId=" + storeId;
    }

    /**
     * 取消任务
     */
    @PostMapping("/cancel/{taskId}")
    public String cancelTask(@PathVariable Long taskId,
                             @RequestParam(defaultValue = "1") Long storeId,
                             RedirectAttributes ra) {
        publisherService.cancelTask(taskId);
        ra.addFlashAttribute("success", "任务已取消");
        return "redirect:/admin/publish?storeId=" + storeId;
    }

    // ====== 内容发布页 ======

    /**
     * 内容发布页 - 选择内容并分发到多平台
     */
    @GetMapping("/content")
    public String publishContent(@RequestParam(defaultValue = "1") Long storeId,
                                 @RequestParam(required = false) Long contentId,
                                 Model model) {
        List<StoreContent> contents = contentRepo.findByStoreIdOrderByCreatedAtDesc(storeId);
        List<PlatformAccount> accounts = publisherService.getAccounts(storeId);

        model.addAttribute("contents", contents);
        model.addAttribute("accounts", accounts);
        model.addAttribute("storeId", storeId);
        model.addAttribute("contentId", contentId);
        model.addAttribute("platformNames", MultiPlatformPublisherService.getPlatformNames());
        model.addAttribute("pageTitle", "内容分发");
        return "admin/publish/content";
    }
}
