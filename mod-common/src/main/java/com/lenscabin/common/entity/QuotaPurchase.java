package com.lenscabin.common.entity;

import jakarta.persistence.*;
import lombok.Data;
import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 采购记录（SaaS→商家）
 * type=TRYON 按次 / type=MODEL 按token
 */
@Data
@Entity
@Table(name = "lc_quota_purchase")
public class QuotaPurchase {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private Long factoryId;

    @Column(nullable = false, length = 20)
    private String quotaType;    // TRYON / MODEL

    private Integer tryonAmount = 0;    // 火山次数（type=TRYON时）
    private Long modelAmount = 0L;      // token数（type=MODEL时）

    @Column(nullable = false, precision = 10, scale = 2)
    private BigDecimal unitPrice;        // 单价（次单价 / token单价）

    @Column(nullable = false, precision = 12, scale = 2)
    private BigDecimal totalAmount;      // 总价 = amount * unitPrice

    @Column(length = 50)
    private String paymentStatus = "PAID"; // PAID / UNPAID / REFUNDED

    @Column(length = 200)
    private String remark;

    @Column(length = 50)
    private String operator;    // SaaS操作员

    private LocalDateTime createdAt = LocalDateTime.now();
}