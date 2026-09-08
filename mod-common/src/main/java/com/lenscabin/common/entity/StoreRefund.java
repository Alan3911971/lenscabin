package com.lenscabin.common.entity;

import jakarta.persistence.*;
import lombok.Data;
import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 退换货管理
 */
@Data
@Entity
@Table(name = "lc_store_refund")
public class StoreRefund {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private Long storeId;

    private Long orderId;

    /** C端申请人姓名（MEMBER-CENTER-DB-003 新增） */
    private String customerName;

    /** C端申请人手机号（MEMBER-CENTER-DB-003 新增，售后按手机号查询） */
    private String customerPhone;
    @Column(length = 20)
    private String refundType;      // RETURN / EXCHANGE

    @Column(length = 200)
    private String reason;

    @Column(precision = 10, scale = 2)
    private BigDecimal refundAmount;

    @Column(length = 20)
    private String status = "SUBMITTED"; // SUBMITTED / APPROVED / REJECTED / COMPLETED

    @Column(length = 200)
    private String rejectReason;

    @Column(length = 50)
    private String handledBy;

    private LocalDateTime createdAt = LocalDateTime.now();
    private LocalDateTime updatedAt = LocalDateTime.now();

    // 眼镜行业售后扩展
    @Column(length = 20)
    private String orderSource;     // STORE / ONLINE / CHANNEL
    @Column(length = 20)
    private String afterSaleType;   // ONLY_REFUND / RETURN_REFUND / REMAKE / REPAIR / LENS_CHANGE / CARE
    private Integer remakeCount = 0; // 重配次数
    @Column(length = 20)
    private String warrantyStatus;  // IN / OUT
    @Column(columnDefinition = "TEXT")
    private String oldPrescription; // 原处方 JSON
    @Column(columnDefinition = "TEXT")
    private String newPrescription;   // 新处方 JSON

    @PreUpdate
    public void preUpdate() { this.updatedAt = LocalDateTime.now(); }
}
