package com.lenscabin.common.entity;

import jakarta.persistence.*;
import lombok.Data;
import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 营销活动 - 优惠券/满减/秒杀
 */
@Data
@Entity
@Table(name = "lc_store_promotion")
public class StorePromotion {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private Long storeId;

    @Column(nullable = false, length = 30)
    private String promoType;         // COUPON / FULL_REDUCTION / SECKILL / GROUP_BUY

    @Column(nullable = false, length = 200)
    private String title;

    @Column(columnDefinition = "TEXT")
    private String description;

    @Column(length = 500)
    private String coverImage;

    @Column(precision = 10, scale = 2)
    private BigDecimal discountAmount;  // 优惠金额(满减/优惠券)

    @Column(precision = 10, scale = 2)
    private BigDecimal thresholdAmount; // 满减门槛

    @Column(nullable = false, precision = 10, scale = 2)
    private BigDecimal seckillPrice;   // 秒杀价格(秒杀类型)

    private int totalQuantity = 0;     // 总发行量
    private int usedQuantity = 0;      // 已领取/已使用
    private int limitPerPerson = 1;    // 每人限领

    private LocalDateTime startTime;
    private LocalDateTime endTime;

    @Column(length = 20)
    private String status = "DRAFT";   // DRAFT / ACTIVE / ENDED / CANCELLED

    private LocalDateTime createdAt = LocalDateTime.now();
    private LocalDateTime updatedAt = LocalDateTime.now();

    @PreUpdate
    public void preUpdate() { this.updatedAt = LocalDateTime.now(); }
}