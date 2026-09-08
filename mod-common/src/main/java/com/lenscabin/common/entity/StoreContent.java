package com.lenscabin.common.entity;

import jakarta.persistence.*;
import lombok.Data;
import java.time.LocalDateTime;

/**
 * 门店微信素材库 - 文章/公告/图文
 */
@Data
@Entity
@Table(name = "lc_store_content")
public class StoreContent {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private Long storeId;

    @Column(nullable = false, length = 20)
    private String contentType;       // ARTICLE / NOTICE / IMAGE_TEXT

    @Column(nullable = false, length = 200)
    private String title;

    @Column(columnDefinition = "TEXT")
    private String content;           // 富文本HTML

    @Column(length = 500)
    private String coverImage;        // 封面图

    @Column(length = 200)
    private String summary;           // 摘要

    @Column(length = 100)
    private String tags;              // 标签(逗号分隔)

    @Column(length = 20)
    private String status = "DRAFT";  // DRAFT / PUBLISHED

    private int viewCount = 0;
    private int likeCount = 0;

    private LocalDateTime publishedAt;
    private LocalDateTime createdAt = LocalDateTime.now();
    private LocalDateTime updatedAt = LocalDateTime.now();

    @PreUpdate
    public void preUpdate() { this.updatedAt = LocalDateTime.now(); }
}