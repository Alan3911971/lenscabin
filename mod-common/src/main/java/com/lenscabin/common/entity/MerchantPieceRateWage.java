package com.lenscabin.common.entity;

import jakarta.persistence.*;
import lombok.Data;
import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 计件工资
 */
@Data
@Entity
@Table(name = "lc_merchant_piece_wage", indexes = {
    @Index(name = "idx_wage_month", columnList = "factoryId,month")
})
public class MerchantPieceRateWage {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private Long factoryId;

    @Column(length = 50)
    private String workerName;

    /** 年月: 202607 */
    @Column(nullable = false, length = 10)
    private String month;

    @Column(length = 30)
    private String processType;

    @Column(length = 100)
    private String processName;

    /** 完工数 */
    private int totalQty;

    /** 计件单价 */
    @Column(precision = 8, scale = 2)
    private BigDecimal unitPrice;

    /** 计件总额 */
    @Column(precision = 10, scale = 2)
    private BigDecimal totalWage;

    /** DRAFT, CONFIRMED, PAID */
    @Column(length = 20)
    private String status = "DRAFT";

    @Column(length = 500)
    private String remark;

    private LocalDateTime createdAt = LocalDateTime.now();
    private LocalDateTime updatedAt = LocalDateTime.now();

    @PreUpdate
    public void preUpdate() { this.updatedAt = LocalDateTime.now(); }
}
