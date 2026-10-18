package com.lenscabin.common.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 商品现场建档日志（2026-10-18 新增）
 *
 * <p>为什么需要：App 里「＋ 现场建档」以前只是弹个窗，<b>什么都不落库</b> ——
 * 商品建完就没了记录，出问题（价格填错、谁建的）无从查证。
 * 这张表把每一次建档都记下来，顺带给记录页的「现场建档」tab 提供补货线索
 * （同一商品名反复被录入 = 该补货了）。
 *
 * <p>配套 {@code migration_product_create_log_20261018.sql}。
 */
@Data
@Entity
@Table(name = "lc_product_create_log")
public class ProductCreateLog {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** 商品归属工厂（lc_merchant_product.factory_id） */
    @Column(nullable = false)
    private Long factoryId;

    /** 建出来的商品 ID（建档失败时为 null） */
    private Long productId;

    /** 建档门店（哪个店在建） */
    private Long storeId;

    /** 建档员工 */
    private Long staffId;

    /** 商品名（冗余存一份：商品改名后仍可追溯当时建的是什么） */
    @Column(nullable = false, length = 200)
    private String productName;

    @Column(nullable = false, precision = 10, scale = 2)
    private BigDecimal retailPrice;

    @Column(precision = 10, scale = 2)
    private BigDecimal costPrice;

    @Column(length = 20)
    private String productType;

    @Column(length = 50)
    private String productCategory;

    @Column(length = 100)
    private String barcode;

    /**
     * 是否需要加工。
     * <p>★ 三态，别用 {@code IFNULL(x,0)} 判断：{@code 1}=勾选需要加工、
     * {@code 0}=明确不需要、{@code null}=没设置（等价于"没勾"，但与"明确不需要"不是一回事）。
     */
    @Column(name = "need_processing")
    private Boolean needProcessing;

    /** 标签照 URL —— 店长事后审"价格填得对不对"的唯一依据 */
    @Column(length = 500)
    private String tagPhotoUrl;

    /** 建档来源：APP / BACKEND */
    @Column(length = 20)
    private String source = "APP";

    /**
     * 审核状态：NONE=不审核（2026-10-18 用户定：建完直接可用）；
     * 预留 APPROVED / REJECTED 便于以后要审时不用改表。
     */
    @Column(length = 20)
    private String auditStatus = "NONE";

    private LocalDateTime createdAt = LocalDateTime.now();
}
