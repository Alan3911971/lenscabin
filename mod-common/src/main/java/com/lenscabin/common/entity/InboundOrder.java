package com.lenscabin.common.entity;

import jakarta.persistence.*;
import lombok.Data;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 入库单
 */
@Data
@Entity
@Table(name = "lc_inbound_order")
public class InboundOrder {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 50, unique = true)
    private String orderNo;         // 入库单号

    @Column(nullable = false)
    private Long storeId;             // 入库门店

    @Column(length = 20)
    private String inboundType;       // PURCHASE / TRANSFER / RETURN / STOCKTAKE_PROFIT / AI_AUTO

    private Long fromStoreId;         // 调拨来源门店（调拨入库）
    private Long supplierId;          // 供应商ID（采购入库）

    @Column(length = 200)
    private String supplierName;      // 供应商名称

    @Column(precision = 12, scale = 2)
    private BigDecimal totalAmount;   // 入库成本金额

    private Integer totalQty;         // 入库总数量

    @Column(length = 20)
    private String status = "PENDING"; // PENDING / APPROVED / REJECTED / CANCELLED

    @Column(length = 200)
    private String remark;

    @Column(columnDefinition = "TEXT")
    private String itemsJson;       // 入库商品列表（JSON格式）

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

