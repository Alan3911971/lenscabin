package com.lenscabin.saas.service;

import com.lenscabin.common.entity.VoiceCallBlacklist;
import com.lenscabin.common.entity.VoiceCallTask;
import com.lenscabin.common.repository.VoiceCallBlacklistRepository;
import com.lenscabin.common.repository.VoiceCallTaskRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * 外呼任务队列服务
 *
 * 任务生命周期：
 *   PENDING → (入队) → QUEUED → (呼叫) → RINGING → (完成) → SUCCESS
 *                                               → FAILED → (重试) → QUEUED
 *                                                       → (超限) → FAILED(最终)
 *                                                       → (黑名单) → BLACKLISTED
 *   PENDING → (黑名单检查) → BLACKLISTED
 *   PENDING → (取消) → CANCELLED
 *
 * 重试策略：指数退避 baseInterval * 2^retryCount
 */
@Service
public class VoiceCallTaskService {

    private static final Logger log = LoggerFactory.getLogger(VoiceCallTaskService.class);

    private final VoiceCallTaskRepository taskRepo;
    private final VoiceCallBlacklistRepository blacklistRepo;
    private final VoiceCallService voiceCallService;

    // 自动黑名单阈值：连续失败 N 次后自动加入黑名单
    private static final int AUTO_BLACKLIST_THRESHOLD = 3;
    // 每次轮询最多处理的任务数
    private static final int BATCH_SIZE = 10;

    public VoiceCallTaskService(VoiceCallTaskRepository taskRepo,
                                VoiceCallBlacklistRepository blacklistRepo,
                                VoiceCallService voiceCallService) {
        this.taskRepo = taskRepo;
        this.blacklistRepo = blacklistRepo;
        this.voiceCallService = voiceCallService;
    }

    // ====== 生产者 API ======

    /**
     * 创建外呼任务
     *
     * @param storeId   门店ID
     * @param phone     被叫号码
     * @param ttsParams 模板变量JSON
     * @param scene     场景标识
     * @param orderNo   关联订单号（可选）
     * @return 创建的 task
     */
    @Transactional
    public VoiceCallTask createTask(Long storeId, String phone, String ttsParams,
                                    String scene, String orderNo) {
        // 黑名单检查
        if (blacklistRepo.existsByStoreIdAndPhone(storeId, phone)) {
            log.warn("[VoiceTask] 号码 {} 在黑名单中，任务标记为 BLACKLISTED", phone);
            VoiceCallTask task = buildTask(storeId, phone, ttsParams, scene, orderNo);
            task.setStatus("BLACKLISTED");
            task.setLastError("号码在黑名单中");
            task.setCompletedAt(LocalDateTime.now());
            return taskRepo.save(task);
        }

        VoiceCallTask task = buildTask(storeId, phone, ttsParams, scene, orderNo);
        task.setStatus("PENDING");
        task = taskRepo.save(task);
        log.info("[VoiceTask] 创建外呼任务 id={} phone={} scene={}", task.getId(), phone, scene);
        return task;
    }

    /**
     * 批量创建外呼任务
     */
    @Transactional
    public List<VoiceCallTask> createBatch(Long storeId, List<Map<String, String>> calls, String scene) {
        List<VoiceCallTask> tasks = calls.stream()
                .map(c -> createTask(storeId, c.get("phone"), c.get("ttsParams"), scene, c.get("orderNo")))
                .toList();
        log.info("[VoiceTask] 批量创建 {} 个外呼任务", tasks.size());
        return tasks;
    }

    /**
     * 入队待处理任务（PENDING → QUEUED）
     */
    @Transactional
    public int enqueuePending() {
        List<VoiceCallTask> pending = taskRepo.findByStatusIn(List.of("PENDING"));
        int count = 0;
        for (VoiceCallTask task : pending) {
            // 再次检查黑名单（可能创建后被加入）
            if (blacklistRepo.existsByStoreIdAndPhone(task.getStoreId(), task.getPhone())) {
                task.setStatus("BLACKLISTED");
                task.setLastError("入队时命中黑名单");
                task.setCompletedAt(LocalDateTime.now());
            } else {
                task.setStatus("QUEUED");
            }
            taskRepo.save(task);
            count++;
        }
        if (count > 0) log.info("[VoiceTask] 入队 {} 个任务", count);
        return count;
    }

    // ====== 消费者（定时轮询） ======

    /**
     * 定时轮询：处理 QUEUED 任务（每 30 秒执行一次）
     */
    @Scheduled(fixedDelay = 30000)
    public void processQueuedTasks() {
        // 先入队 PENDING 任务
        enqueuePending();

        List<VoiceCallTask> queued = taskRepo.findByStatusAndNextRetryAtBeforeOrNextRetryAtIsNullOrderByCreatedAtAsc(
                "QUEUED", LocalDateTime.now());
        if (queued.isEmpty()) return;

        int processed = 0;
        for (VoiceCallTask task : queued) {
            if (processed >= BATCH_SIZE) break;
            try {
                processTask(task);
                processed++;
            } catch (Exception e) {
                log.error("[VoiceTask] 处理任务 {} 异常: {}", task.getId(), e.getMessage());
            }
        }
        if (processed > 0) log.info("[VoiceTask] 本轮处理 {} 个外呼任务", processed);
    }

    /**
     * 处理单个任务
     */
    @Transactional
    public void processTask(VoiceCallTask task) {
        // 再次检查黑名单
        if (blacklistRepo.existsByStoreIdAndPhone(task.getStoreId(), task.getPhone())) {
            task.setStatus("BLACKLISTED");
            task.setLastError("处理时命中黑名单");
            task.setCompletedAt(LocalDateTime.now());
            taskRepo.save(task);
            return;
        }

        task.setStatus("RINGING");
        taskRepo.save(task);

        // 获取阿里云配置
        voiceCallService.configureFromConfig(task.getStoreId());

        // 执行呼叫
        Map<String, Object> result = voiceCallService.callSingle(
                task.getPhone(), task.getTtsParams() != null ? task.getTtsParams() : "{}", 0);

        boolean success = Boolean.TRUE.equals(result.get("success"));
        if (success) {
            task.setStatus("SUCCESS");
            task.setCallId((String) result.getOrDefault("callId", ""));
            task.setCompletedAt(LocalDateTime.now());
            task.setResultData("{\"status\":\"SUCCESS\"}");
            log.info("[VoiceTask] 外呼成功 id={} phone={} callId={}", task.getId(), task.getPhone(), task.getCallId());
        } else {
            handleFailure(task, (String) result.getOrDefault("error", "未知错误"));
        }
        taskRepo.save(task);
    }

    // ====== 重试逻辑 ======

    /**
     * 处理失败：判断是否重试
     */
    private void handleFailure(VoiceCallTask task, String error) {
        task.setRetryCount(task.getRetryCount() + 1);
        task.setLastError(error);

        if (task.getRetryCount() >= task.getMaxRetries()) {
            // 超过最大重试次数 → 最终失败
            task.setStatus("FAILED");
            task.setCompletedAt(LocalDateTime.now());
            log.warn("[VoiceTask] 外呼失败(最终) id={} phone={} retried={}次 error={}",
                    task.getId(), task.getPhone(), task.getRetryCount(), error);

            // 达到自动黑名单阈值则加入黑名单
            if (task.getRetryCount() >= AUTO_BLACKLIST_THRESHOLD) {
                autoBlacklist(task.getStoreId(), task.getPhone(),
                        "连续" + task.getRetryCount() + "次呼叫失败");
            }
        } else {
            // 指数退避：baseInterval * 2^retryCount
            int interval = task.getBaseInterval() * (1 << (task.getRetryCount() - 1));
            task.setNextRetryAt(LocalDateTime.now().plusSeconds(interval));
            task.setStatus("QUEUED");
            log.warn("[VoiceTask] 外呼失败 id={} phone={} 第{}次重试 等待{}秒 error={}",
                    task.getId(), task.getPhone(), task.getRetryCount(), interval, error);
        }
    }

    /**
     * 手动重试 FAILED 任务
     */
    @Transactional
    public VoiceCallTask retryTask(Long taskId) {
        VoiceCallTask task = taskRepo.findById(taskId).orElse(null);
        if (task == null) return null;
        if (!"FAILED".equals(task.getStatus())) return task;

        // 黑名单检查
        if (blacklistRepo.existsByStoreIdAndPhone(task.getStoreId(), task.getPhone())) {
            task.setStatus("BLACKLISTED");
            task.setLastError("重试时命中黑名单");
            task.setCompletedAt(LocalDateTime.now());
            taskRepo.save(task);
            return task;
        }

        task.setStatus("QUEUED");
        task.setRetryCount(0);
        task.setLastError(null);
        task.setNextRetryAt(null);
        task.setCompletedAt(null);
        taskRepo.save(task);
        log.info("[VoiceTask] 手动重试 id={} phone={}", taskId, task.getPhone());
        return task;
    }

    /**
     * 取消任务
     */
    @Transactional
    public void cancelTask(Long taskId) {
        taskRepo.findById(taskId).ifPresent(task -> {
            if ("PENDING".equals(task.getStatus()) || "QUEUED".equals(task.getStatus())) {
                task.setStatus("CANCELLED");
                task.setCompletedAt(LocalDateTime.now());
                taskRepo.save(task);
            }
        });
    }

    // ====== 黑名单管理 ======

    /**
     * 手动添加黑名单
     */
    @Transactional
    public VoiceCallBlacklist addBlacklist(Long storeId, String phone, String reason, String remark) {
        if (blacklistRepo.existsByStoreIdAndPhone(storeId, phone)) {
            return blacklistRepo.findByStoreIdAndPhone(storeId, phone).orElse(null);
        }
        VoiceCallBlacklist bl = new VoiceCallBlacklist();
        bl.setStoreId(storeId);
        bl.setPhone(phone);
        bl.setReason(reason != null ? reason : "MANUAL");
        bl.setRemark(remark);
        bl = blacklistRepo.save(bl);

        // 将同号码的 PENDING/QUEUED 任务标记为 BLACKLISTED
        List<VoiceCallTask> tasks = taskRepo.findByStoreIdAndStatusOrderByCreatedAtDesc(storeId, "PENDING");
        tasks.addAll(taskRepo.findByStoreIdAndStatusOrderByCreatedAtDesc(storeId, "QUEUED"));
        for (VoiceCallTask t : tasks) {
            if (phone.equals(t.getPhone())) {
                t.setStatus("BLACKLISTED");
                t.setLastError("被加入黑名单");
                t.setCompletedAt(LocalDateTime.now());
                taskRepo.save(t);
            }
        }

        log.info("[VoiceTask] 添加黑名单 storeId={} phone={} reason={}", storeId, phone, reason);
        return bl;
    }

    /**
     * 从黑名单移除
     */
    @Transactional
    public void removeBlacklist(Long storeId, String phone) {
        blacklistRepo.deleteByStoreIdAndPhone(storeId, phone);
        log.info("[VoiceTask] 移出黑名单 storeId={} phone={}", storeId, phone);
    }

    /**
     * 自动黑名单
     */
    private void autoBlacklist(Long storeId, String phone, String remark) {
        VoiceCallBlacklist bl = new VoiceCallBlacklist();
        bl.setStoreId(storeId);
        bl.setPhone(phone);
        bl.setReason("AUTO_FAIL");
        bl.setRemark(remark);
        blacklistRepo.save(bl);
        log.warn("[VoiceTask] 自动黑名单 storeId={} phone={} reason={}", storeId, phone, remark);
    }

    // ====== 查询 ======

    public List<VoiceCallTask> getTasks(Long storeId, String status) {
        if (status != null && !status.isBlank()) {
            return taskRepo.findByStoreIdAndStatusOrderByCreatedAtDesc(storeId, status);
        }
        return taskRepo.findByStoreIdOrderByCreatedAtDesc(storeId);
    }

    public List<VoiceCallBlacklist> getBlacklists(Long storeId) {
        return blacklistRepo.findByStoreIdOrderByCreatedAtDesc(storeId);
    }

    public long getPendingCount(Long storeId) {
        return taskRepo.countByStoreIdAndStatus(storeId, "PENDING");
    }

    public long getFailedCount(Long storeId) {
        return taskRepo.countByStoreIdAndStatus(storeId, "FAILED");
    }

    // ====== 内部方法 ======

    private VoiceCallTask buildTask(Long storeId, String phone, String ttsParams,
                                    String scene, String orderNo) {
        VoiceCallTask task = new VoiceCallTask();
        task.setStoreId(storeId);
        task.setPhone(phone);
        task.setTtsParams(ttsParams);
        task.setScene(scene);
        task.setOrderNo(orderNo);
        return task;
    }
}
