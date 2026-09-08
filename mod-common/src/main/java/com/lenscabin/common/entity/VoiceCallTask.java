package com.lenscabin.common.entity;

import jakarta.persistence.*;
import lombok.Data;
import java.time.LocalDateTime;

/**
 * 外呼任务
 *
 * 阿里云语音外呼的任务队列，支持重试和状态追踪。
 * 状态流转: PENDING → QUEUED → RINGING → SUCCESS
 *                                      → FAILED → (重试) → QUEUED
 *                                      → BLACKLISTED (命中黑名单)
 */
@Data
@Entity
@Table(name = "lc_voice_call_task", indexes = {
    @Index(name = "idx_task_status", columnList = "status"),
    @Index(name = "idx_task_store", columnList = "storeId,status"),
    @Index(name = "idx_task_phone", columnList = "phone")
})
public class VoiceCallTask {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private Long storeId;

    @Column(nullable = false, length = 20)
    private String phone;

    /** 语音模板Code（来自 SaasConfig aliyun.tts.voiceCode） */
    @Column(length = 100)
    private String ttsCode;

    /** 语音模板变量JSON，如 {"customer":"张三","orderNo":"LC2026..."} */
    @Column(columnDefinition = "TEXT")
    private String ttsParams;

    /** 场景标识: pickup(取镜提醒), appointment(预约提醒), promotion(营销), notice(通知) */
    @Column(length = 50)
    private String scene;

    /** 关联订单号（可选） */
    @Column(length = 100)
    private String orderNo;

    /**
     * 任务状态
     * PENDING      - 待处理
     * QUEUED       - 已入队列（等待呼叫）
     * RINGING      - 呼叫中
     * SUCCESS      - 呼叫成功
     * FAILED       - 呼叫失败（可重试）
     * BLACKLISTED  - 命中黑名单
     * CANCELLED    - 已取消
     */
    @Column(nullable = false, length = 20)
    private String status = "PENDING";

    /** 已重试次数 */
    @Column(nullable = false)
    private int retryCount = 0;

    /** 最大重试次数（默认3次） */
    @Column(nullable = false)
    private int maxRetries = 3;

    /** 每次重试间隔递增基数（秒），实际 = baseInterval * 2^retryCount */
    @Column(nullable = false)
    private int baseInterval = 60;

    /** 最后一次错误信息 */
    @Column(columnDefinition = "TEXT")
    private String lastError;

    /** 阿里云返回的 CallId */
    @Column(length = 100)
    private String callId;

    /** 呼叫结果数据（JSON：时长、挂断原因等） */
    @Column(columnDefinition = "TEXT")
    private String resultData;

    /** 下次可重试时间 */
    private LocalDateTime nextRetryAt;

    /** 计划执行时间（null=立即） */
    private LocalDateTime scheduledAt;

    /** 完成时间 */
    private LocalDateTime completedAt;

    @Column(nullable = false, updatable = false)
    private LocalDateTime createdAt = LocalDateTime.now();

    private LocalDateTime updatedAt = LocalDateTime.now();

    @PreUpdate
    public void preUpdate() {
        this.updatedAt = LocalDateTime.now();
    }
}
