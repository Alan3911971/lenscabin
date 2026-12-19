package com.lenscabin.common.entity;

import jakarta.persistence.*;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 加工厂对门店的月度结算单（2026-12-01）。
 *
 * <p>加工厂按「元/副」谈好价，一个月跟门店结一次。每月每店一条，
 * 副数、单价、金额在「标记已结」时快照下来 —— 之后再改单价、订单被退，
 * 已经结过的账不会被改写，对账才有依据。</p>
 */
@Data
@Entity
@Table(name = "lc_proc_factory_settle",
        uniqueConstraints = @UniqueConstraint(name = "uk_factory_type_store_month",
                columnNames = {"proc_factory_id", "store_type", "store_id", "settle_month"}))
public class ProcFactorySettle {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "proc_factory_id", nullable = false)
    private Long procFactoryId;

    /**
     * 门店类型：PLATFORM=平台门店（store_id 是 lc_store.id），EXTERNAL=外协门店（store_id 是外协店 id）。
     *
     * <p>加工厂会接平台外的店送来的活，两类店在同一个结算表里，用这个字段分开，
     * 否则两家不同来源的店 id 撞上会串账。</p>
     */
    @Column(name = "store_type", nullable = false, length = 16)
    private String storeType = "PLATFORM";

    @Column(name = "store_id", nullable = false)
    private Long storeId;

    @Column(name = "store_name", length = 100)
    private String storeName;

    /** 结算月份 YYYY-MM */
    @Column(name = "settle_month", nullable = false, length = 7)
    private String settleMonth;

    /** 结算时的单价快照（元/副），可能为空=当时没定价 */
    @Column(name = "unit_price", precision = 10, scale = 2)
    private BigDecimal unitPrice;

    /** 本月完工副数 */
    @Column(nullable = false)
    private Integer qty = 0;

    /** 应收 = qty × unit_price */
    @Column(nullable = false, precision = 12, scale = 2)
    private BigDecimal amount = BigDecimal.ZERO;

    @Column(nullable = false, length = 20)
    private String status = "SETTLED";

    @Column(length = 200)
    private String remark;

    @Column(name = "settled_at")
    private LocalDateTime settledAt;

    @Column(name = "created_at")
    private LocalDateTime createdAt = LocalDateTime.now();
}
