package com.lenscabin.common.entity;

import jakarta.persistence.*;
import lombok.Data;
import java.math.BigDecimal;

/**
 * 入库单明细
 */
@Data
@Entity
@Table(name = "lc_inbound_order_item")
public class InboundOrderItem {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private Long inboundOrderId;

    @Column(nullable = false)
    private Long merchantProductId;

    @Column(length = 200)
    private String productName;

    @Column(length = 50)
    private String productCode;

    @Column(length = 100)
    private String batchNo;       // 批次号

    private Integer qty;          // 入库数量

    @Column(precision = 12, scale = 2)
    private BigDecimal costPrice; // 入库成本价

    @Column(precision = 12, scale = 2)
    private BigDecimal amount;    // 小计

    @Column(length = 20)
    private String degreeInfo;    // 度数信息（镜片）

    @Column(length = 50)
    private String location;      // 货位
}

