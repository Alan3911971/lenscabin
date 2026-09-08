package com.lenscabin.saas.service;

import com.lenscabin.common.entity.PlatformAccount;
import com.lenscabin.common.entity.StoreContent;
import com.lenscabin.common.entity.VideoPublishTask;
import com.lenscabin.common.repository.PlatformAccountRepository;
import com.lenscabin.common.repository.StoreContentRepository;
import com.lenscabin.common.repository.VideoPublishTaskRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.*;

/**
 * 多平台视频分发服务
 *
 * 支持平台: 抖音(DOUYIN)、快手(KUAISHOU)、小红书(XIAOHONGSHU)、B站(BILIBILI)、微信视频号(WECHAT_VIDEO)
 *
 * 未配置真实 API 时运行模拟模式(SIMULATED)，
 * 配置后对接各平台开放 API。
 */
@Service
public class MultiPlatformPublisherService {

    private static final Logger log = LoggerFactory.getLogger(MultiPlatformPublisherService.class);

    private final PlatformAccountRepository accountRepo;
    private final VideoPublishTaskRepository taskRepo;
    private final StoreContentRepository contentRepo;

    /** 平台显示名称映射 */
    private static final Map<String, String> PLATFORM_NAMES = Map.of(
        "DOUYIN", "抖音",
        "KUAISHOU", "快手",
        "XIAOHONGSHU", "小红书",
        "BILIBILI", "哔哩哔哩",
        "WECHAT_VIDEO", "微信视频号"
    );

    public MultiPlatformPublisherService(PlatformAccountRepository accountRepo,
                                         VideoPublishTaskRepository taskRepo,
                                         StoreContentRepository contentRepo) {
        this.accountRepo = accountRepo;
        this.taskRepo = taskRepo;
        this.contentRepo = contentRepo;
    }

    // ====== 平台账号管理 ======

    public List<PlatformAccount> getAccounts(Long storeId) {
        return accountRepo.findByStoreIdOrderByPlatformAsc(storeId);
    }

    @Transactional
    public PlatformAccount saveAccount(PlatformAccount account) {
        // 检查是否已有同平台记录
        Optional<PlatformAccount> existing = accountRepo.findByStoreIdAndPlatform(
                account.getStoreId(), account.getPlatform());
        if (existing.isPresent()) {
            PlatformAccount e = existing.get();
            e.setAppId(account.getAppId());
            e.setAppSecret(account.getAppSecret());
            e.setAccessToken(account.getAccessToken());
            e.setAccountName(account.getAccountName());
            e.setStatus(account.getStatus());
            e.setDailyLimit(account.getDailyLimit());
            return accountRepo.save(e);
        }
        account.setPlatformName(PLATFORM_NAMES.getOrDefault(account.getPlatform(), account.getPlatform()));
        return accountRepo.save(account);
    }

    @Transactional
    public void deleteAccount(Long accountId) {
        accountRepo.deleteById(accountId);
    }

    // ====== 分发任务 ======

    /**
     * 创建分发任务 - 将内容分发到指定平台
     */
    @Transactional
    public VideoPublishTask createTask(Long storeId, Long contentId, String platform,
                                       String videoUrl, String coverUrl,
                                       String description, String hashtags,
                                       LocalDateTime scheduledAt) {
        StoreContent content = contentRepo.findById(contentId).orElse(null);
        if (content == null) {
            log.warn("[Publisher] 内容 {} 不存在", contentId);
            return null;
        }

        // 检查频控
        PlatformAccount account = accountRepo.findByStoreIdAndPlatform(storeId, platform).orElse(null);
        if (account != null && account.getTodayPublishCount() >= account.getDailyLimit()) {
            log.warn("[Publisher] 平台 {} 今日发布已达上限 ({})", platform, account.getDailyLimit());
            return null;
        }

        VideoPublishTask task = new VideoPublishTask();
        task.setStoreId(storeId);
        task.setContentId(contentId);
        task.setContentTitle(content.getTitle());
        task.setPlatform(platform);
        task.setVideoUrl(videoUrl);
        task.setCoverUrl(coverUrl);
        task.setDescription(description != null ? description : content.getSummary());
        task.setHashtags(hashtags);
        task.setScheduledAt(scheduledAt);
        task.setStatus(scheduledAt != null ? "SCHEDULED" : "PENDING");
        task = taskRepo.save(task);

        // 更新内容状态
        if (content.getStatus() != null && content.getStatus().equals("DRAFT")) {
            content.setStatus("PUBLISHED");
            content.setPublishedAt(LocalDateTime.now());
            contentRepo.save(content);
        }

        // 立即发布（非定时）
        if (scheduledAt == null) {
            publish(task);
        } else {
            log.info("[Publisher] 定时任务已创建 id={} platform={} scheduledAt={}",
                    task.getId(), platform, scheduledAt);
        }

        return task;
    }

    /**
     * 批量分发到多个平台
     */
    @Transactional
    public List<VideoPublishTask> createBatch(Long storeId, Long contentId,
                                              List<String> platforms,
                                              String videoUrl, String coverUrl,
                                              String description, String hashtags) {
        List<VideoPublishTask> tasks = new ArrayList<>();
        for (String platform : platforms) {
            VideoPublishTask task = createTask(storeId, contentId, platform,
                    videoUrl, coverUrl, description, hashtags, null);
            if (task != null) tasks.add(task);
        }
        return tasks;
    }

    /**
     * 执行发布
     */
    @Transactional
    public void publish(VideoPublishTask task) {
        task.setStatus("PUBLISHING");
        taskRepo.save(task);

        try {
            PlatformAccount account = accountRepo.findByStoreIdAndPlatform(
                    task.getStoreId(), task.getPlatform()).orElse(null);

            if (account == null || account.getAccessToken() == null || account.getAccessToken().isBlank()) {
                // 模拟发布
                simulatePublish(task);
            } else {
                // 真实发布（各平台API不同，此处为抽象入口）
                realPublish(task, account);
            }
        } catch (Exception e) {
            task.setStatus("FAILED");
            task.setErrorMessage("发布异常: " + e.getMessage());
            taskRepo.save(task);
            log.error("[Publisher] 发布失败 id={} platform={}: {}", task.getId(), task.getPlatform(), e.getMessage());
        }
    }

    /**
     * 模拟发布
     */
    private void simulatePublish(VideoPublishTask task) {
        String mockId = task.getPlatform().toLowerCase() + "_vid_" + System.currentTimeMillis();
        task.setStatus("SUCCESS");
        task.setPlatformItemId(mockId);
        task.setPlatformUrl("https://mock." + task.getPlatform().toLowerCase() + ".com/video/" + mockId);
        task.setPublishedAt(LocalDateTime.now());
        task.setViewCount(new Random().nextInt(500) + 50);
        task.setLikeCount(new Random().nextInt(50) + 5);
        taskRepo.save(task);

        // 更新平台今日发布计数
        accountRepo.findByStoreIdAndPlatform(task.getStoreId(), task.getPlatform()).ifPresent(acct -> {
            acct.setTodayPublishCount(acct.getTodayPublishCount() + 1);
            accountRepo.save(acct);
        });

        log.info("[Publisher] 模拟发布成功 id={} platform={} itemId={}",
                task.getId(), task.getPlatform(), mockId);
    }

    /**
     * 真实发布（占位，各平台需继承实现）
     */
    private void realPublish(VideoPublishTask task, PlatformAccount account) {
        // 各平台 API 对接实际入口
        // 抖音: https://open.douyin.com/api/douyin/v1/video/upload/
        // 快手: https://open.kuaishou.com/rest/openapi/video/upload
        // 小红书: https://open.xiaohongshu.com/api/v1/note/post
        // B站: https://api.bilibili.com/x/space/arc/upload
        // 视频号: 微信视频号发布API

        // 当前简化为模拟发布
        simulatePublish(task);

        log.info("[Publisher] 真实发布对接待实现 platform={}", task.getPlatform());
    }

    // ====== 定时处理 ======

    /**
     * 处理待发布和定时到期的任务
     */
    @Transactional
    public int processPendingTasks() {
        List<VideoPublishTask> pending = taskRepo.findByStatusOrderByCreatedAtAsc("PENDING");
        List<VideoPublishTask> scheduled = taskRepo.findByStatusAndScheduledAtBeforeOrderByScheduledAtAsc(
                "SCHEDULED", LocalDateTime.now());

        int count = 0;
        for (VideoPublishTask task : pending) {
            publish(task);
            count++;
        }
        for (VideoPublishTask task : scheduled) {
            publish(task);
            count++;
        }
        if (count > 0) {
            log.info("[Publisher] 本轮处理 {} 个分发任务", count);
        }
        return count;
    }

    // ====== 手动操作 ======

    @Transactional
    public VideoPublishTask retryTask(Long taskId) {
        VideoPublishTask task = taskRepo.findById(taskId).orElse(null);
        if (task == null || !"FAILED".equals(task.getStatus())) return task;
        task.setStatus("PENDING");
        task.setErrorMessage(null);
        taskRepo.save(task);
        publish(task);
        return task;
    }

    @Transactional
    public void cancelTask(Long taskId) {
        taskRepo.findById(taskId).ifPresent(task -> {
            if ("PENDING".equals(task.getStatus()) || "SCHEDULED".equals(task.getStatus())) {
                task.setStatus("FAILED");
                task.setErrorMessage("已取消");
                taskRepo.save(task);
            }
        });
    }

    // ====== 统计查询 ======

    public List<VideoPublishTask> getTasks(Long storeId, String platform) {
        if (platform != null && !platform.isBlank()) {
            return taskRepo.findByStoreIdAndPlatformOrderByCreatedAtDesc(storeId, platform);
        }
        return taskRepo.findByStoreIdOrderByCreatedAtDesc(storeId);
    }

    public List<VideoPublishTask> getContentTasks(Long contentId) {
        return taskRepo.findByContentIdOrderByPlatformAsc(contentId);
    }

    public Map<String, Object> getStats(Long storeId) {
        Map<String, Object> stats = new LinkedHashMap<>();
        List<VideoPublishTask> all = taskRepo.findByStoreIdOrderByCreatedAtDesc(storeId);
        long total = all.size();
        long success = all.stream().filter(t -> "SUCCESS".equals(t.getStatus())).count();
        long failed = all.stream().filter(t -> "FAILED".equals(t.getStatus())).count();
        int totalViews = all.stream().mapToInt(VideoPublishTask::getViewCount).sum();
        int totalLikes = all.stream().mapToInt(VideoPublishTask::getLikeCount).sum();

        stats.put("total", total);
        stats.put("success", success);
        stats.put("failed", failed);
        stats.put("totalViews", totalViews);
        stats.put("totalLikes", totalLikes);
        return stats;
    }

    public static Map<String, String> getPlatformNames() {
        return PLATFORM_NAMES;
    }
}
