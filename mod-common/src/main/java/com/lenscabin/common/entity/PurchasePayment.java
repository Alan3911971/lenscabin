package com.lenscabin.common.entity;

import jakarta.persistence.*;
import lombok.Data;
import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 门店采购付款流水 (PROC-10)
 * 每笔付款登记生成一条流水,记录本次支付金额与支付后状态
 */
@Data
@Entity
@Table(name = "lc_purchase_payment")
public class PurchasePayment {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** 关联采购单 lc_purchase_order.id */
    @Column(nullable = false)
    private Long purchaseOrderId;

    /** 采购单号(冗余,便于按单查询) */
    @Column(length = 50)
    private String orderNo;

    /** 门店ID */
    @Column(nullable = false)
    private Long storeId;

    /** 本次支付金额 */
    @Column(precision = 12, scale = 2)
    private BigDecimal payAmount;

    /** MONTHLY / QUARTERLY / CASH / WEEKLY */
    @Column(length = 20)
    private String settlementType;

    /** 本次支付后采购单支付状态: UNPAID / INSTALLMENT / FULL */
    @Column(length = 20)
    private String paymentStatus;

    /** 支付方式: CASH / BANK / ALIPAY / WECHAT */
    @Column(length = 20)
    private String method;

    /** 操作人 */
    @Column(length = 50)
    private String operator;

    @Column(length = 200)
    private String remark;

    private LocalDateTime createdAt = LocalDateTime.now();
}
