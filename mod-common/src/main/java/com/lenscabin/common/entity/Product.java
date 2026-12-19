package com.lenscabin.common.entity;

import jakarta.persistence.*;
import lombok.Data;
import java.math.BigDecimal;
import java.time.LocalDateTime;

@Data
@Entity
@Table(name = "lc_product")
public class Product {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private Long siteId;

    @Column(nullable = false)
    private Long categoryId;

    @Column(nullable = false, length = 200)
    private String name;             // 产品名称

    @Column(columnDefinition = "TEXT")
    private String description;      // 产品描述

    @Column(length = 500)
    private String mainImage;        // 主图

    @Column(length = 2000)
    private String images;           // 多图 (JSON Array)

    @Column(nullable = false, precision = 10, scale = 2)
    private BigDecimal price;        // 价格

    private BigDecimal originalPrice; // 原价

    @Column(length = 50)
    private String frameMaterial;    // 镜框材质

    @Column(length = 50)
    private String frameColor;       // 镜框颜色

    @Column(length = 50)
    private String frameShape;       // 镜框形状

    @Column(length = 20)
    private String gender = "UNISEX";  // 适配性别 MALE/FEMALE/UNISEX

    @Column(length = 20)
    private String ageGroup = "ALL";   // 适配年龄段 KID/YOUTH/MIDDLE/ELDER/ALL

    @Column(length = 100)
    private String brand;            // 品牌

    private Integer stock = 0;       // 库存
    private Integer salesCount = 0;  // 销量

    @Column(length = 20)
    private String status = "ACTIVE"; // ACTIVE, INACTIVE, OUT_OF_STOCK

    private Boolean aiTryon = false; // 支持 AI 试戴

    private LocalDateTime createdAt = LocalDateTime.now();
    private LocalDateTime updatedAt = LocalDateTime.now();

    // ===== 眼镜行业 + 二级库库存扩展字段 =====
    @Column(length = 20)
    private String productType;         // FRAME / LENS / FINISHED / CARE / SERVICE
    @Column(length = 50)
    private String productCode;         // 商品编码
    @Column(length = 50)
    private String lensRefractiveIndex; // 折射率：1.56 / 1.60 / 1.67 / 1.74
    @Column(length = 100)
    private String lensFunction;        // 渐进多焦点 / 防蓝光 / 变色 等
    @Column(length = 100)
    private String degreeRange;         // 度数范围：如 -8.00 ~ +6.00
    @Column(length = 50)
    private String frameSize;             // 镜框尺寸：52□18-140
    @Column(length = 20)
    private String supplier;              // 默认供应商
    private BigDecimal costPrice;         // 成本价
    private Integer safetyStock = 10;   // 安全库存
    // 门店二级库聚合（非必须，可由 StoreProduct 汇总）
    @Transient private Integer totalStoreStock;
    @Transient private Integer lockedStock;
    @Transient private Integer availableStock;

    @PreUpdate
    public void preUpdate() { this.updatedAt = LocalDateTime.now(); }

    @Transient
    public String getPriceDisplay() {
        return "¥" + price;
    }

    @Transient
    public boolean hasDiscount() {
        return originalPrice != null && originalPrice.compareTo(price) > 0;
    }
}
