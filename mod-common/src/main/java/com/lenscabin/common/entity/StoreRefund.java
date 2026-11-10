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

    @Transient
    private String orderNo;  // 关联订单号（非数据库字段，查询时填充）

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
    private String oldPrescription; // 原验光处置单 JSON
    @Column(columnDefinition = "TEXT")
    private String newPrescription;   // 新验光处置单 JSON

    // 退货物流信息
    @Column(length = 50)
    private String returnExpressCompany;  // 退货快递公司
    @Column(length = 100)
    private String returnExpressNo;       // 退货快递单号
    private LocalDateTime returnShippedAt;  // 退货发货时间
    private LocalDateTime returnReceivedAt; // 商家确认收货时间

    // 支付对账信息
    @Column(length = 32)
    private String platform;            // 支付平台 WECHAT / ALIPAY
    @Column(length = 64)
    private String transactionId;         // 支付单号
    @Column(length = 64)
    private String refundTransactionId;   // 退款单号

    @PreUpdate
    public void preUpdate() { this.updatedAt = LocalDateTime.now(); }
}
