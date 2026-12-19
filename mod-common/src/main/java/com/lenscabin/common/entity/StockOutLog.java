package com.lenscabin.common.entity;

import jakarta.persistence.*;
import lombok.Data;
import java.time.LocalDateTime;

/**
 * 出库记录 (PH1-12 + 门店采购)
 */
@Data
@Entity
@Table(name = "lc_stock_out_log")
public class StockOutLog {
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

    /** 关联配镜单号 (lc_spectacle_order.id) */
    private Long orderId;

    /** 出库原因: SALE / DAMAGE / TRANSFER / PURCHASE / 其他 */
    @Column(length = 200)
    private String reason;

    @Column(length = 50)
    private String operator;

    /** 关联采购单 lc_purchase_order.id */
    private Long purchaseOrderId;

    private LocalDateTime createdAt = LocalDateTime.now();
}
