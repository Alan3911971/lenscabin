package com.lenscabin.common.entity;
import jakarta.persistence.*;
import lombok.Data;
import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 门店采购订单
 * 流程: PENDING → IN_PRODUCTION → READY_SHIP → SHIPPED → RECEIVED → COMPLETED
 */
@Data
@Entity
@Table(name = "lc_purchase_order")
public class PurchaseOrder {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private Long storeId;

    @Column(length = 50)
    private String orderNo;

    @Column(length = 200)
    private String supplierName;

    /** PENDING/IN_PRODUCTION/READY_SHIP/SHIPPED/RECEIVED/COMPLETED/CANCELLED */
    @Column(length = 20)
    private String status = "PENDING";

    @Column(precision = 12, scale = 2)
    private BigDecimal totalAmount;

    /** JSON: [{skuType,skuId,skuName,qty,price}] */
    @Column(columnDefinition = "TEXT")
    private String items;

    // ───────────────── 商家生产/出库关联 ─────────────────
    /** 关联工单 lc_merchant_work_order.id */
    private Long workOrderId;

    // ───────────────── 付款 ─────────────────
    /** UNPAID / INSTALLMENT / FULL / CREDIT */
    @Column(length = 20)
    private String paymentStatus;

    /** FULL / INSTALLMENT / CREDIT */
    @Column(length = 20)
    private String settlementType;

    @Column(precision = 12, scale = 2)
    private BigDecimal paymentAmount = BigDecimal.ZERO;

    private LocalDateTime paidAt;

    // ───────────────── 物流 ─────────────────
    /** 物流公司: SF(顺丰速运)/YT(圆通速递)/ZT(中通快递)/DB(德邦物流)/PICKUP(门店自提) */
    @Column(length = 50)
    private String logisticsCompany;

    /** 快递单号 */
    @Column(length = 100)
    private String trackingNo;

    private LocalDateTime shippedAt;
    private LocalDateTime receivedAt;

    // ───────────────── 时间戳 ─────────────────
    private LocalDateTime createdAt = LocalDateTime.now();
    private LocalDateTime updatedAt = LocalDateTime.now();

    @PrePersist
    public void prePersist() {
        this.createdAt = LocalDateTime.now();
        this.updatedAt = LocalDateTime.now();
    }

    @PreUpdate
    public void preUpdate() {
        this.updatedAt = LocalDateTime.now();
    }
}
