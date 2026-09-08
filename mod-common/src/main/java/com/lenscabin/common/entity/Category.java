package com.lenscabin.common.entity;

import jakarta.persistence.*;
import lombok.Data;
import java.time.LocalDateTime;

/**
 * 分类(配镜行业版)
 * categoryType: FRAME=镜架分类 / LENS=镜片分类 / FUNCTION=功能分类
 */
@Data
@Entity
@Table(name = "lc_category")
public class Category {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private Long siteId;           // 所属站点

    @Column(length = 20)
    private String categoryType;   // FRAME / LENS / FUNCTION (NULL=旧电商分类)

    @Column(nullable = false, length = 100)
    private String name;           // 分类名称

    @Column(length = 500)
    private String description;    // 分类描述

    @Column(length = 255)
    private String imageUrl;       // 分类图片/图标

    private Long parentId;         // 父分类 ID (支持多级分类, max 3级)
    private Integer sortOrder = 0; // 排序

    @Column(length = 20)
    private String status = "ACTIVE";

    private Boolean needProcessing = true;  // 是否需要加工

    private LocalDateTime createdAt = LocalDateTime.now();
}
