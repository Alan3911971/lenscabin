package com.lenscabin.common.entity;

import jakarta.persistence.*;
import lombok.Data;

import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * 每日经营简报缓存（2026-11-30）
 *
 * <p>一天一条（store_id + brief_date 唯一）。存在的意义是省钱：
 * 店主一天会打开很多次，简报只该生成一次、扣一次分。</p>
 */
@Data
@Entity
@Table(name = "lc_store_ai_briefing")
public class StoreAiBriefing {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private Long storeId;

    @Column(nullable = false)
    private LocalDate briefDate;

    @Lob
    @Column(columnDefinition = "TEXT")
    private String statsJson;

    @Column(length = 500)
    private String summary;

    @Column(length = 2000)
    private String todosJson;

    /** 1=AI 生成，0=规则兜底（AI 未配置或调用失败） */
    private Integer aiUsed = 0;

    private Integer credits = 0;

    private LocalDateTime createdAt = LocalDateTime.now();
}
