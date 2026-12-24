package com.lenscabin.common.entity;

import jakarta.persistence.*;
import lombok.Data;
import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 库存调拨单
 * 总仓/门店A 出库 → 门店B 确认 → 自动入库
 * 状态流转: PENDING(待确认) → CONFIRMED(已确认) / CANCELLED(已取消)
 */
@Data
@Entity
@Table(name = "lc_transfer_order", indexes = {
    @Index(name = "idx_transfer_from", columnList = "fromStoreId,status"),
    @Index(name = "idx_transfer_to", columnList = "toStoreId,status")
})
public class TransferOrder {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** 调拨单号 */
    @Column(nullable = false, length = 50, unique = true)
    private String transferNo;

    /** 调出门店ID（总仓或门店A） */
    @Column(nullable = false)
    private Long fromStoreId;

    /** 调入门店ID */
    @Column(nullable = false)
    private Long toStoreId;

    /** 调出门店名称（冗余） */
    @Column(length = 100)
    private String fromStoreName;

    /** 调入门店名称（冗余） */
    @Column(length = 100)
    private String toStoreName;

    /** 调拨商品列表 JSON: [{"productId":1,"productName":"...","quantity":10,"costPrice":100.00}] */
    @Column(columnDefinition = "TEXT")
    private String itemsJson;

    /** 总数量 */
    private Integer totalQty = 0;

    /** 调拨成本金额 */
    @Column(precision = 12, scale = 2)
    private BigDecimal totalAmount = BigDecimal.ZERO;

    /** PENDING(待确认) / CONFIRMED(已确认) / CANCELLED(已取消) */
    @Column(nullable = false, length = 20)
    private String status = "PENDING";

    /** 备注 */
    @Column(length = 500)
    private String remark;

    /** 创建人（出库操作人） */
    @Column(length = 50)
    private String createdBy;

    /** 确认人（入库操作人） */
    @Column(length = 50)
    private String confirmedBy;

    /** 确认时间 */
    private LocalDateTime confirmedAt;

    /** 出库时间 */
    private LocalDateTime outboundAt;

    /** 入库时间 */
    private LocalDateTime inboundAt;

    /** 结算状态: UNSETTLED(待结算) / SETTLED(已完成结算) */
    @Column(length = 20)
    private String settlementStatus = "UNSETTLED";

    /** 已结算金额（支持部分结算） */
    @Column(precision = 12, scale = 2)
    private BigDecimal settledAmount = BigDecimal.ZERO;

    /** 结算完成时间 */
    private LocalDateTime settledAt;

    /** 结算完成操作人 */
    @Column(length = 50)
    private String settledBy;

    /** 收款方式: 对公转账 / 现金 / 微信 / 支付宝 / 其他 */
    @Column(length = 20)
    private String payMethod;

    @Column(nullable = false, updatable = false)
    private LocalDateTime createdAt = LocalDateTime.now();

    private LocalDateTime updatedAt = LocalDateTime.now();

    @PreUpdate
    public void preUpdate() { this.updatedAt = LocalDateTime.now(); }

    /** 已结算金额（兼容历史行 NULL） */
    public BigDecimal getSettledAmountSafe() {
        return settledAmount != null ? settledAmount : BigDecimal.ZERO;
    }

    /** 待结算金额（兼容历史行 NULL，不为负） */
    public BigDecimal getDueAmount() {
        BigDecimal t = totalAmount != null ? totalAmount : BigDecimal.ZERO;
        return t.subtract(getSettledAmountSafe()).max(BigDecimal.ZERO);
    }
}
