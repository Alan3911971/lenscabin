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