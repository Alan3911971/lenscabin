package com.lenscabin.common.entity;

import jakarta.persistence.*;
import lombok.Data;
import java.time.LocalDateTime;

/**
 * 门店工厂店装修模板
 * 存储首页布局配置(JSON)、色彩风格、状态
 */
@Data
@Entity
@Table(name = "lc_store_decoration")
public class StoreDecoration {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private Long storeId;

    @Column(length = 100)
    private String templateName;      // 模板名称

    @Column(columnDefinition = "TEXT")
    private String layoutConfig;      // JSON: 首页模块布局配置

    @Column(length = 100)
    private String primaryColor = "#2563EB";      // 主色

    @Column(length = 100)
    private String secondaryColor = "#7C3AED";    // 辅色

    @Column(length = 100)
    private String backgroundColor = "#F8FAFC";   // 背景色

    @Column(length = 500)
    private String bannerImage;       // 顶部Banner图

    @Column(length = 200)
    private String logoImage;         // Logo

    @Column(length = 500)
    private String homeModules;       // JSON: 首页启用的模块列表

    @Column(length = 20)
    private String status = "DRAFT";  // DRAFT / PUBLISHED

    private LocalDateTime publishedAt;
    private LocalDateTime createdAt = LocalDateTime.now();
    private LocalDateTime updatedAt = LocalDateTime.now();

    @PreUpdate
    public void preUpdate() { this.updatedAt = LocalDateTime.now(); }
}