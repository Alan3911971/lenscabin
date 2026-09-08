package com.lenscabin.common.entity;

import jakarta.persistence.*;
import lombok.Data;
import java.time.LocalDateTime;

/**
 * 商家级模型API额度（批发维度）
 * 按token计
 */
@Data
@Entity
@Table(name = "lc_wholesale_quota_model")
public class WholesaleQuotaModel {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true)
    private Long factoryId;

    private Long totalPurchased = 0L;      // SaaS采购总token数
    private Long totalDistributed = 0L;    // 已分销给门店总token数
    private Long balance = 0L;             // 商家剩余可分销token数

    private LocalDateTime updatedAt = LocalDateTime.now();

    @PreUpdate
    public void preUpdate() { this.updatedAt = LocalDateTime.now(); }
}