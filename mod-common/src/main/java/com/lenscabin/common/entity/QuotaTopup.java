package com.lenscabin.common.entity;

import jakarta.persistence.*;
import lombok.Data;
import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 额度充值台账（入账凭证）
 *
 * 与 lc_quota_consumption（流向＝花出去）配对，构成双账本：
 *   balance = SUM(topup.amount WHERE status='EFFECTIVE') - SUM(consumption)
 *
 * 建表背景（2026-10-27）：历史上门店额度被多处「直接 setBalance」，加了钱却没有凭证，
 * 导致 100 万 token 与 700 次试戴查不到任何来源。本表上线后，任何加余额的动作必须留一条记录。
 *
 * 注意：生产 MySQL 5.7，实体必须与表结构严格一致（ddl-auto 非 none，写错会反向改表）。
 */
@Data
@Entity
@Table(name = "lc_quota_topup")
public class QuotaTopup {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** 门店ID；工厂批发充值时为 null */
    private Long storeId;

    /** 工厂ID；纯 SaaS 直连时为 null */
    private Long factoryId;

    /** MODEL / TRYON */
    @Column(nullable = false, length = 20)
    private String quotaType;

    /** 入账数量：token 数 或 试戴次数 */
    @Column(nullable = false)
    private Long amount;

    /** WECHAT_PAY / SAAS_MANUAL / ADJUST_LEGACY / ADJUST_DRIFT / LEGACY_MIGRATED / PROMO */
    @Column(nullable = false, length = 32)
    private String channel;

    /** 单价（元/token 或 元/次），历史调整可为空 */
    @Column(precision = 12, scale = 6)
    private BigDecimal unitPrice;

    /** 实付金额（元），历史调整可为空 */
    @Column(precision = 12, scale = 2)
    private BigDecimal totalAmount;

    /** 外部支付单号（微信 out_trade_no），表上有唯一索引，用于幂等 */
    @Column(length = 64)
    private String paymentRef;

    /** EFFECTIVE / REVOKED */
    @Column(nullable = false, length = 16)
    private String status = "EFFECTIVE";

    /** 入账后余额快照，便于回溯 */
    private Long balanceAfter;

    /** 操作人 */
    @Column(length = 64)
    private String operator;

    @Column(length = 500)
    private String remark;

    private LocalDateTime createdAt = LocalDateTime.now();
}
