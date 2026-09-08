package com.lenscabin.common.entity;

import jakarta.persistence.*;
import lombok.Data;
import java.math.BigDecimal;
import java.time.LocalDateTime;

@Data
@Entity
@Table(name = "lc_frame")
public class Frame {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private Long factoryId;             // 所属商家

    @Column(nullable = false, length = 100)
    private String name;                // 镜架名称

    @Column(length = 100)
    private String brand;               // 镜架品牌

    @Column(length = 50)
    private String frameMaterial;       // 材质: TR90/钛合金/板材/金属

    @Column(length = 50)
    private String frameColor;          // 颜色

    @Column(length = 50)
    private String frameShape;          // 形状: 圆/方/猫眼/飞行员

    @Column(length = 20)
    private String frameSize;           // 尺寸: 小/中/大

    @Column(length = 50)
    private String source;              // 来源: SELF(自产) / PURCHASE(外采)

    @Column(length = 500)
    private String mainImage;           // 主图

    @Column(length = 2000)
    private String images;              // 多图(JSON Array)

    @Column(precision = 10, scale = 2)
    private BigDecimal supplyPrice;     // 供货价(商家给门店)

    @Column(precision = 10, scale = 2)
    private BigDecimal retailPrice;     // 建议零售价

    @Column(length = 20)
    private String status = "ACTIVE";   // ACTIVE / INACTIVE

    @Column(columnDefinition = "TEXT")
    private String description;         // 镜架描述

    private Boolean aiTryon = true;     // 支持AI试戴
    private String recommendedFaceShapes; // 推荐脸型(逗号分隔 OVAL,ROUND)
    private Integer stock = 0;          // 商家总仓库存

    private LocalDateTime createdAt = LocalDateTime.now();
    private LocalDateTime updatedAt = LocalDateTime.now();

    @PreUpdate
    public void preUpdate() { this.updatedAt = LocalDateTime.now(); }
}