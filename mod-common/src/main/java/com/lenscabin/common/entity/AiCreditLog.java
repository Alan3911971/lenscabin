package com.lenscabin.common.entity;

import jakarta.persistence.*;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * AI 积分流水（2026-11-30）
 *
 * <p>对账恒等式：{@code balance = SUM(change_amount)}，
 * 每一笔充值/赠送/消耗/退还都必须留一条，禁止只改余额不写流水。</p>
 */
@Data
@Entity
@Table(name = "lc_ai_credit_log")
public class AiCreditLog {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private Long storeId;

    /** 变动值：正数入账，负数消耗 */
    @Column(nullable = false)
    private Integer changeAmount;

    /** 变动后余额，便于核对 */
    @Column(nullable = false)
    private Integer balanceAfter;

    /** TOPUP 充值 / GIFT 赠送 / CONSUME 消耗 / REFUND 退还 */
    @Column(nullable = false, length = 20)
    private String refType;

    @Column(length = 50)
    private String actionKey;

    @Column(length = 100)
    private String actionName;

    /** 本次实际 token，仅后台成本核算，不对店主展示 */
    private Long tokens = 0L;

    @Column(length = 500)
    private String remark;

    private Long refId;

    private LocalDateTime createdAt = LocalDateTime.now();
}
