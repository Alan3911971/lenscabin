package com.lenscabin.common.entity;

import jakarta.persistence.*;
import lombok.Data;
import java.math.BigDecimal;
import java.time.LocalDateTime;

@Data
@Entity
@Table(name = "lc_lens_product")
public class LensProduct {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private Long factoryId;

    @Column(nullable = false, length = 100)
    private String name;                // 镜片名称

    @Column(length = 50)
    private String brand;               // 品牌: 蔡司/依视路/明月/万新

    @Column(length = 20)
    private String refractiveIndex;     // 折射率: 1.56/1.60/1.67/1.74

    @Column(length = 50)
    private String features;            // 功能: 防蓝光,变色,渐进,偏光,抗疲劳(逗号分隔)

    @Column(precision = 10, scale = 2)
    private BigDecimal supplyPrice;     // 供货价

    @Column(precision = 10, scale = 2)
    private BigDecimal retailPrice;     // 建议零售价

    @Column(length = 20)
    private String status = "ACTIVE";

    @Column(columnDefinition = "TEXT")
    private String description;

    private LocalDateTime createdAt = LocalDateTime.now();
    private LocalDateTime updatedAt = LocalDateTime.now();

    @PreUpdate
    public void preUpdate() { this.updatedAt = LocalDateTime.now(); }
}