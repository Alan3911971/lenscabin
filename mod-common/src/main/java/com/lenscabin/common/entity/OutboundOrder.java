package com.lenscabin.common.entity;

import jakarta.persistence.*;
import lombok.Data;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 出库单
 */
@Data
@Entity
@Table(name = "lc_outbound_order")
public class OutboundOrder {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 50, unique = true)
    private String orderNo;         // 出库单号

    @Column(nullable = false)
    private Long storeId;             // 出库门店

    @Column(length = 20)
    private String outboundType;      // SALE / TRANSFER / STOCKTAKE_LOSS / DAMAGE

    private Long toStoreId;             // 调拨目标门店
    private Long orderId;               // 关联订单ID

    @Column(length = 50)
    private String relatedOrderNo;    // 关联订单号

    @Column(precision = 12, scale = 2)
    private BigDecimal totalAmount;   // 出库成本金额

    private Integer totalQty;         // 出库总数量

    @Column(length = 20)
    private String status = "PENDING"; // PENDING / APPROVED / REJECTED / CANCELLED

    @Column(length = 200)
    private String remark;

    @Column(columnDefinition = "TEXT")
    private String itemsJson;       // 出库商品列表JSON

    @Column(length = 50)
    private String createdBy;

    @Column(length = 50)
    private String approvedBy;

    private LocalDateTime approvedAt;

    private LocalDateTime createdAt = LocalDateTime.now();
    private LocalDateTime updatedAt = LocalDateTime.now();

    @PreUpdate
    public void preUpdate() { this.updatedAt = LocalDateTime.now(); }
}

