package com.lenscabin.common.entity;

import jakarta.persistence.*;
import lombok.Data;
import java.time.LocalDateTime;

/**
 * AI内容生产流水线任务
 */
@Data
@Entity
@Table(name = "lc_ai_content_pipeline")
public class ContentPipeline {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "task_id", length = 64, unique = true, nullable = false)
    private String taskId;

    @Column(name = "store_id")
    private Long storeId;

    @Column(name = "user_id")
    private Long userId;

    @Column(length = 256)
    private String title;

    @Column(length = 20)
    private String mode = "STEP_REVIEW";

    @Column(name = "current_step")
    private Integer currentStep = 0;

    @Column(length = 20)
    private String status = "PENDING";

    @Column(name = "step1_input", columnDefinition = "TEXT")
    private String step1Input;
    @Column(name = "step1_output", columnDefinition = "TEXT")
    private String step1Output;
    @Column(name = "step1_status", length = 20)
    private String step1Status = "PENDING";
    @Column(name = "step1_review_note", columnDefinition = "TEXT")
    private String step1ReviewNote;

    @Column(name = "selected_topic", columnDefinition = "TEXT")
    private String selectedTopic;

    @Column(name = "image_urls", columnDefinition = "TEXT")
    private String imageUrls;

    @Column(name = "video_url", length = 500)
    private String videoUrl;

    @Column(name = "video_status", length = 20)
    private String videoStatus = "NONE";

    @Column(name = "video_task_id", length = 128)
    private String videoTaskId;

    @Column(name = "step2_input", columnDefinition = "TEXT")
    private String step2Input;
    @Column(name = "step2_output", columnDefinition = "TEXT")
    private String step2Output;
    @Column(name = "step2_status", length = 20)
    private String step2Status = "PENDING";
    @Column(name = "step2_review_note", columnDefinition = "TEXT")
    private String step2ReviewNote;

    @Column(name = "step3_input", columnDefinition = "TEXT")
    private String step3Input;
    @Column(name = "step3_output", columnDefinition = "TEXT")
    private String step3Output;
    @Column(name = "step3_status", length = 20)
    private String step3Status = "PENDING";
    @Column(name = "step3_review_note", columnDefinition = "TEXT")
    private String step3ReviewNote;

    @Column(name = "step4_input", columnDefinition = "TEXT")
    private String step4Input;
    @Column(name = "step4_output", columnDefinition = "TEXT")
    private String step4Output;
    @Column(name = "step4_status", length = 20)
    private String step4Status = "PENDING";
    @Column(name = "step4_review_note", columnDefinition = "TEXT")
    private String step4ReviewNote;

    @Column(name = "step5_input", columnDefinition = "TEXT")
    private String step5Input;
    @Column(name = "step5_output", columnDefinition = "TEXT")
    private String step5Output;
    @Column(name = "step5_status", length = 20)
    private String step5Status = "PENDING";
    @Column(name = "step5_review_note", columnDefinition = "TEXT")
    private String step5ReviewNote;

    /* ---- 各步骤真实执行时间（2026-11-03 补充，解决大屏「平均生产时长」无真源：
     * updated_at 被历次批量改写污染（同一条算出 20 天），只有步骤级时间戳才能
     * 剔除人工审核间隔、只统计 AI 生成段。started=该步进入执行，completed=产出落库。
     * 失败的步骤 completed 保持 NULL；重跑会覆盖 started。存量 10 行不回填（当时未记录）。---- */
    @Column(name = "step1_started_at")
    private LocalDateTime step1StartedAt;
    @Column(name = "step1_completed_at")
    private LocalDateTime step1CompletedAt;
    @Column(name = "step2_started_at")
    private LocalDateTime step2StartedAt;
    @Column(name = "step2_completed_at")
    private LocalDateTime step2CompletedAt;
    @Column(name = "step3_started_at")
    private LocalDateTime step3StartedAt;
    @Column(name = "step3_completed_at")
    private LocalDateTime step3CompletedAt;
    @Column(name = "step4_started_at")
    private LocalDateTime step4StartedAt;
    @Column(name = "step4_completed_at")
    private LocalDateTime step4CompletedAt;
    @Column(name = "step5_started_at")
    private LocalDateTime step5StartedAt;
    @Column(name = "step5_completed_at")
    private LocalDateTime step5CompletedAt;

    @Column(name = "final_content", columnDefinition = "TEXT")
    private String finalContent;

    /* ---- T4 内容 facts 溯源（2026-11-03，docs/T4内容facts溯源_设计稿_v1.md）：
     * step2/step3 产出落库后由 FactAuditService 做确定性核验（matched/unsourced/contradicted
     * 三态 JSON），审核页据此提示「有据/无来源/与商品不符」。1 列、可空、零回填（红线：
     * 不建知识库后台、不让模型自证、不回填历史）。核验开关 facts.audit.enabled，默认关。---- */
    @Column(name = "facts_audit", columnDefinition = "TEXT")
    private String factsAudit;

    @Column(name = "publish_status", length = 20)
    private String publishStatus = "DRAFT";

    @Column(name = "publish_platforms", length = 255)
    private String publishPlatforms;

    @Column(name = "publish_result", columnDefinition = "TEXT")
    private String publishResult;

    /** 定时发布时间（2026-10-16 修复：此前 retry_count 与本字段叠了两个 @Column，
     *  注解不可重复，导致 retry_count 映射丢失、编译直接失败） */
    @Column(name = "scheduled_at")
    private LocalDateTime scheduledAt;

    /** 失败重跑次数（每次步骤执行失败 +1，步骤成功后清零） */
    @Column(name = "retry_count")
    private Integer retryCount = 0;

    /** 最近一次失败原因（步骤号 + 摘要，最长500） */
    @Column(name = "last_error", length = 500)
    private String lastError;

    /**
     * 视频生成实际扣掉的积分数（2026-12-02 新增）。
     * 退款必须按实扣数退，不能按当前价目表重算——店主生成时是 60 分、
     * 中途你把价格改成 40 分，按现价退就会少退 20 分。
     */
    @Column(name = "video_credits")
    private Integer videoCredits = 0;

    @Column(name = "created_at")
    private LocalDateTime createdAt = LocalDateTime.now();

    @Column(name = "updated_at")
    private LocalDateTime updatedAt = LocalDateTime.now();

    /** 软删标记：0=正常，1=已删除。删除后列表不再展示，数据保留可恢复 */
    @Column(name = "deleted")
    private Integer deleted = 0;

    @PreUpdate
    public void preUpdate() { this.updatedAt = LocalDateTime.now(); }
}
