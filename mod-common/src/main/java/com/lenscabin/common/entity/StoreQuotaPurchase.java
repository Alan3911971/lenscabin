package com.lenscabin.common.entity;

import jakarta.persistence.*;
import lombok.Data;
import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 门店向商家购买额度记录
 * 门店付费给商家 → 商家确认到账 → 门店余额增加
 */
@Data
@Entity
@Table(name = "lc_store_quota_purchase", indexes = {
    @Index(name = "idx_sqc_store", columnList = "storeId"),
    @Index(name = "idx_sqc_factory", columnList = "factoryId"),
    @Index(name = "idx_sqc_status", columnList = "paymentStatus")
})
public class StoreQuotaPurchase {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private Long storeId;

    @Column(nullable = false)
    private Long factoryId;

    /** TRYON / MODEL */
    @Column(nullable = false, length = 20)
    private String quotaType;

    /** 购买的试戴次数（quotaType=TRYON） */
    private Integer tryonAmount = 0;

    /** 购买的Token数（quotaType=MODEL） */
    private Long modelAmount = 0L;

    /** 单价（商家设定） */
    @Column(precision = 10, scale = 4)
    private BigDecimal unitPrice;

    /** 总价 */
    @Column(precision = 12, scale = 2)
    private BigDecimal totalAmount;

    /** UNPAID(待确认) / PAID(已到账) / REJECTED(已拒绝) */
    @Column(length = 20)
    private String paymentStatus = "UNPAID";

    /** 支付方式: WECHAT / ALIPAY / CASH / BALANCE */
    @Column(length = 20)
    private String paymentMethod;

    /** 支付凭证（转账截图URL等） */
    @Column(length = 500)
    private String paymentProof;

    @Column(length = 200)
    private String remark;

    /** 商家确认人 */
    @Column(length = 50)
    private String confirmedBy;

    private LocalDateTime confirmedAt;

    private LocalDateTime createdAt = LocalDateTime.now();
}
