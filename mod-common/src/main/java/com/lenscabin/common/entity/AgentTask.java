package com.lenscabin.common.entity;

import jakarta.persistence.*;
import lombok.Data;
import java.time.LocalDateTime;

/**
 * Agent任务记录
 * 9大Agent的统一任务表
 */
@Data
@Entity
@Table(name = "lc_agent_task")
public class AgentTask {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private Long storeId;

    @Column(nullable = false, length = 50)
    private String agentType;       // MAVIS/PRODUCT/CONTENT/VIDEO/FRONTEND/MARKETING/DATA/AFTERSALE/DISTRIBUTION

    /**
     * 父任务ID（总管家委派用）。
     *
     * 没有它的时候，一次「店长一句话 → 总管家 → 3 个专业 Bot」会在库里留下 4 条**互不关联**的任务行：
     * 既答不了「这次嘱托总共花了多少」，也答不了「是哪个 Bot 拖了后腿」。
     * null = 本次是顶层任务（人直接下达的）。
     * 约定深度不超过 2：父任务自己带 parent_id 时，子任务不得再委派。
     */
    @Column(name = "parent_id")
    private Long parentId;

    @Column(length = 200)
    private String title;

    @Column(columnDefinition = "TEXT")
    private String inputContent;    // 输入内容(JSON: 提示词/参数等)

    @Column(columnDefinition = "TEXT")
    private String outputContent;   // 输出结果

    @Column(length = 50)
    private String status = "QUEUED"; // QUEUED/PROCESSING/COMPLETED/FAILED

    private Long tokensUsed = 0L;   // 本次消耗token数

    @Column(length = 500)
    private String errorMessage;

    @Column(length = 50)
    private String triggeredBy;     // 触发人

    private LocalDateTime startedAt;
    private LocalDateTime completedAt;
    private LocalDateTime createdAt = LocalDateTime.now();
}