package com.lenscabin.common.entity;

import jakarta.persistence.*;
import lombok.Data;
import java.time.LocalDateTime;

/**
 * 商家级火山图生图额度（批发维度）
 * 软删除替换原lc_site_balance
 */
@Data
@Entity
@Table(name = "lc_wholesale_quota_tryon")
public class WholesaleQuotaTryon {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true)
    private Long factoryId;

    private Integer totalPurchased = 0;   // SaaS采购总数
    private Integer totalDistributed = 0; // 已分销给门店总数
    private Integer balance = 0;          // 商家剩余可分销次数

    private LocalDateTime updatedAt = LocalDateTime.now();

    @PreUpdate
    public void preUpdate() { this.updatedAt = LocalDateTime.now(); }
}