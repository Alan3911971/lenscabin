package com.lenscabin.common.entity;

import jakarta.persistence.*;
import lombok.Data;
import java.time.LocalDateTime;

/**
 * 回访管理
 */
@Data
@Entity
@Table(name = "lc_store_followup")
public class StoreFollowup {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private Long storeId;

    private Long orderId;
    private Long memberId;               // 关联会员(自动生成回访任务时填充)
    @Column(length = 50)
    private String customerName;
    @Column(length = 20)
    private String customerPhone;

    @Column(length = 30)
    private String followupType;      // 7DAY / 30DAY / 90DAY / BIRTHDAY / RENEWAL / COMPLAINT

    private LocalDateTime scheduledAt; // 计划回访时间
    private LocalDateTime executedAt;  // 实际回访时间

    @Column(length = 200)
    private String result;             // 回访结果

    @Column(length = 50)
    private String satisfaction;       // 满意度: SATISFIED / NEUTRAL / UNSATISFIED

    @Column(length = 20)
    private String status = "PENDING"; // PENDING / COMPLETED / SKIPPED

    @Column(length = 50)
    private String executedBy;

    private LocalDateTime createdAt = LocalDateTime.now();
}