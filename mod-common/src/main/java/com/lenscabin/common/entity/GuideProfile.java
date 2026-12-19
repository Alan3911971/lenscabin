package com.lenscabin.common.entity;

import jakarta.persistence.*;
import lombok.Data;
import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 导购档案 — 人员与设备绑定、权限配置、业绩缓存
 */
@Data
@Entity
@Table(name = "lc_guide_profile")
public class GuideProfile {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private Long storeId;

    @Column(nullable = false)
    private Long staffId;              // 关联 StoreStaff

    private Long tryonDeviceId;        // 绑定试戴机(可为空)

    @Column(length = 20)
    private String guideType = "GUIDE"; // GUIDE / SENIOR / MANAGER

    @Column(length = 20)
    private String status = "ACTIVE";   // ACTIVE / INACTIVE

    // 权限字段
    private boolean canChangePrice = false;
    private boolean canViewInventory = true;
    private boolean canOperateDevice = false;

    // 业绩缓存(定期更新)
    @Column(precision = 12, scale = 2)
    private BigDecimal totalSales = BigDecimal.ZERO;

    private int totalOrders = 0;

    @Column(precision = 5, scale = 2)
    private BigDecimal tryonConversionRate = BigDecimal.ZERO;

    @Column(columnDefinition = "TEXT")
    private String notes;

    private LocalDateTime createdAt = LocalDateTime.now();
    private LocalDateTime updatedAt = LocalDateTime.now();

    @PreUpdate
    public void preUpdate() { this.updatedAt = LocalDateTime.now(); }
}

