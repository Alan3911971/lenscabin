package com.lenscabin.common.entity;

import jakarta.persistence.*;
import lombok.Data;
import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 商家设定的门店额度单价
 * 每个商家可独立定价，门店按此价格向商家购买额度
 */
@Data
@Entity
@Table(name = "lc_store_quota_pricing", uniqueConstraints = {
    @UniqueConstraint(columnNames = {"factoryId", "quotaType"})
})
public class StoreQuotaPricing {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private Long factoryId;

    /** TRYON（按次） / MODEL（按万token） */
    @Column(nullable = false, length = 20)
    private String quotaType;

    /** 单价 */
    @Column(nullable = false, precision = 10, scale = 4)
    private BigDecimal unitPrice;

    /** 说明（如"AI试戴单次价格"） */
    @Column(length = 200)
    private String description;

    private LocalDateTime updatedAt = LocalDateTime.now();

    @PreUpdate
    public void preUpdate() { this.updatedAt = LocalDateTime.now(); }
}
