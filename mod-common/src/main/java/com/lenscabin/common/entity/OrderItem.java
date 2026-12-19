package com.lenscabin.common.entity;

import jakarta.persistence.*;
import lombok.Data;
import java.math.BigDecimal;
import java.time.LocalDateTime;

@Data
@Entity
@Table(name = "lc_order_item")
/**
 * @DynamicInsert（2026-10-22）：INSERT 只带非 null 列。
 * 为什么必须加：lc_order_item 新增的 is_discountable 是 NOT NULL DEFAULT 1，
 * 而 Hibernate 默认全列 INSERT —— 手动开单 syncSiteOrder 建的 OrderItem 不带这个字段，
 * 会把 NULL 显式写进去 → 1048「doesn't have a default value」→ 手动开单全挂。
 * 加上后未设置的列走库表默认值（1=可打折，与 not_discountable 全空的现状一致），
 * AI 开单显式 set 时照常写入真实值。
 */
@org.hibernate.annotations.DynamicInsert
public class OrderItem {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private Long orderId;

    @Column(length = 50)
    private String itemType;            // FRAME / LENS / PROCESSING

    private Long frameId;
    @Column(length = 100)
    private String frameName;
    private String frameImage;

    private Long lensId;
    @Column(length = 100)
    private String lensName;

    @Column(length = 50)
    private String material; // 材质（钛合金/TR90/板材/金属）

    /**
     * 规格（2026-10-22 拍照按编码开单新增）：由商品资料拼接而来
     * （折射率/度数范围等），商品资料无数据时留空 —— 不留空不等于编造。
     */
    @Column(length = 200)
    private String spec;

    /**
     * 颜色（2026-10-22 新增列，预留）：商品库 lc_merchant_product 目前没有颜色字段，
     * 门店后台维护颜色后由开单链路回填；当前一律写 null，不猜。
     */
    @Column(length = 50)
    private String color;

    /**
     * 是否可参与折扣：true=可打折。取商品 not_discountable 的<b>反值</b>
     * （not_discountable 生产全为 NULL，实体默认 false → 一律可打折，由导购在待确认单把关）。
     */
    private Boolean isDiscountable;

    private Integer quantity = 1;

    @Column(precision = 10, scale = 2)
    private BigDecimal price;

    /**
     * 下单时的供货价快照（2026-12-03 新增）。
     * 门店分成改为按利润结算（老板口径：店主赚卖货的钱），
     * 利润 = 成交额 − 供货成本。成本必须在成交那一刻固定下来，
     * 否则商品调价会把历史分成算错。
     */
    @Column(precision = 10, scale = 2)
    private BigDecimal supplyPrice;

    @Column(precision = 10, scale = 2)
    private BigDecimal subtotal;
}