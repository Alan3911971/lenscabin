package com.lenscabin.common.entity;

import jakarta.persistence.*;
import lombok.Data;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * 批发销售订单
 *
 * 商家(工厂)接收批发客户/门店的订单，
 * 经过报价审核后自动生成生产工单。
 *
 * 状态: QUOTING(报价中) -> REVIEW(待审核) -> APPROVED(已通过)
 *       -> IN_PRODUCTION(生产中) -> SHIPPED(已发货) -> COMPLETED(已完成)
 *       -> CANCELLED(已取消)
 */
@Data
@Entity
@Table(name = "lc_merchant_sales_order", indexes = {
    @Index(name = "idx_so_factory", columnList = "factoryId,status")
})
public class MerchantSalesOrder {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private Long factoryId;

    /** 订单号 */
    @Column(nullable = false, length = 50, unique = true)
    private String orderNo;

    /** 订单类型: WHOLESALE(批发), STORE(门店配镜), REPAIR(返修) */
    @Column(nullable = false, length = 20)
    private String orderType = "WHOLESALE";

    /** 客户名称 */
    @Column(length = 200)
    private String customerName;

    /** 客户门店ID（门店配镜单来源） */
    private Long sourceStoreId;

    /** 来源配镜单号 */
    @Column(length = 50)
    private String sourceOrderNo;

    /** 产品名称 */
    @Column(length = 200)
    private String productName;

    /** 订购数量 */
    private int quantity = 1;
    private int producedQty;
    private int shippedQty;

    /** 报价金额 */
    @Column(precision = 10, scale = 2)
    private BigDecimal quotedPrice;

    /** 总金额 */
    @Column(precision = 12, scale = 2)
    private BigDecimal totalAmount;

    /** 状态 */
    @Column(nullable = false, length = 20)
    private String status = "QUOTING";

    /** 结算账期: 月结30天/现结/货到付款 */
    @Column(length = 30)
    private String settlementPeriod;

    /** 交货日期 */
    private LocalDate deliveryDate;

    /** 审核人 */
    @Column(length = 50)
    private String reviewer;

    /** 审核意见 */
    @Column(length = 500)
    private String reviewComment;

    /** 关联工单号（自动生成后回填） */
    @Column(length = 50)
    private String workOrderNo;

    @Column(columnDefinition = "TEXT")
    private String notes;

    private LocalDateTime reviewedAt;
    private LocalDateTime shippedAt;
    private LocalDateTime completedAt;

    @Column(nullable = false, updatable = false)
    private LocalDateTime createdAt = LocalDateTime.now();
    private LocalDateTime updatedAt = LocalDateTime.now();

    @PreUpdate
    public void preUpdate() { this.updatedAt = LocalDateTime.now(); }
}
