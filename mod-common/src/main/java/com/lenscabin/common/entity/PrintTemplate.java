package com.lenscabin.common.entity;

import jakarta.persistence.*;
import lombok.Data;
import java.time.LocalDateTime;

/**
 * 打印模板
 *
 * 门店用于打印配镜单、取镜单、价格标签等的自定义模板。
 * 使用 HTML + CSS 定义模板内容，支持变量替换。
 *
 * 系统内置默认模板，门店可自定义。
 */
@Data
@Entity
@Table(name = "lc_print_template", indexes = {
    @Index(name = "idx_print_store", columnList = "storeId,docType")
})
public class PrintTemplate {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** 门店ID（0=系统内置模板） */
    @Column(nullable = false)
    private Long storeId = 0L;

    /**
     * 文档类型
     * SPECTACLE_ORDER  - 配镜单
     * PICKUP_SLIP      - 取镜单
     * PRICE_TAG        - 价格标签
     * MEMBER_CARD      - 会员卡
     * PRESCRIPTION     - 验光处置单
     */
    @Column(nullable = false, length = 30)
    private String docType;

    /** 模板名称 */
    @Column(nullable = false, length = 100)
    private String templateName;

    /** 模板描述 */
    @Column(length = 500)
    private String description;

    /** 模板宽度(mm) */
    private int pageWidth = 210;

    /** 模板高度(mm) */
    private int pageHeight = 297;

    /** CSS 样式 */
    @Column(columnDefinition = "MEDIUMTEXT")
    private String cssContent;

    /** HTML 内容（支持变量占位符） */
    @Column(nullable = false, columnDefinition = "MEDIUMTEXT")
    private String htmlContent;

    /**
     * 可用变量列表（JSON数组）
     * [{"key":"customerName","label":"客户姓名"}, ...]
     */
    @Column(columnDefinition = "TEXT")
    private String availableVariables;

    /** 是否为默认模板 */
    private boolean isDefault = false;

    /** 状态: ACTIVE, DISABLED */
    @Column(length = 20)
    private String status = "ACTIVE";

    private LocalDateTime createdAt = LocalDateTime.now();
    private LocalDateTime updatedAt = LocalDateTime.now();

    @PreUpdate
    public void preUpdate() { this.updatedAt = LocalDateTime.now(); }
}
