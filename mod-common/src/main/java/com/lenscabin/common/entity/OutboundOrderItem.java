package com.lenscabin.common.entity;

import jakarta.persistence.*;
import lombok.Data;
import java.math.BigDecimal;

/**
 * 出库单明细
 */
@Data
@Entity
@Table(name = "lc_outbound_order_item")
public class OutboundOrderItem {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private Long outboundOrderId;

    @Column(nullable = false)
    private Long merchantProductId;

    @Column(length = 200)
    private String productName;

    @Column(length = 50)
    private String productCode;

    @Column(length = 100)
    private String batchNo;

    private Integer qty;

    @Column(precision = 12, scale = 2)
    private BigDecimal costPrice;

    @Column(precision = 12, scale = 2)
    private BigDecimal amount;

    @Column(length = 20)
    private String degreeInfo;
}

