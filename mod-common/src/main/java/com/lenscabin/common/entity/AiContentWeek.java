package com.lenscabin.common.entity;

import jakarta.persistence.*;
import lombok.Data;

import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * 一周内容包（2026-11-30）
 *
 * <p>一周一份：本周第一次打开才调 AI（消耗 {@code CONTENT_PIPELINE}），之后读缓存。
 * 与「内容流水线」（5 步、逐步审核）刻意分开：小店主要的是「今天能发什么」，
 * 不是一条要审五遍的策划案。</p>
 */
@Data
@Entity
@Table(name = "lc_ai_content_week")
public class AiContentWeek {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private Long storeId;

    /** 该周周一 */
    @Column(nullable = false)
    private LocalDate weekStart;

    @Lob
    @Column(columnDefinition = "TEXT")
    private String itemsJson;

    private Integer aiUsed = 0;

    private Integer credits = 0;

    private LocalDateTime createdAt = LocalDateTime.now();
}
