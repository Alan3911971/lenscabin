package com.lenscabin.common.entity;

import jakarta.persistence.*;
import lombok.Data;
import java.time.LocalDateTime;

/**
 * 入库记录 (PH1-12 + 门店采购)
 */
@Data
@Entity
@Table(name = "lc_stock_in_log")
public class StockInLog {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private Long storeId;

    /** FRAME / LENS */
    @Column(nullable = false, length = 10)
    private String skuType;

    @Column(nullable = false)
    private Long skuId;

    @Column(length = 200)
    private String skuName;

    @Column(nullable = false)
    private Integer qty;

    /** 供应商 */
    @Column(length = 100)
    private String supplier;

    /** 批号 */
    @Column(length = 50)
    private String batchNo;

    /** 库位 */
    @Column(length = 50)
    private String location;

    @Column(length = 50)
    private String operator;

    /** 关联采购单 lc_purchase_order.id */
    private Long purchaseOrderId;

    private LocalDateTime createdAt = LocalDateTime.now();
}
