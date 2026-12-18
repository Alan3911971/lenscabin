package com.lenscabin.common.entity;

import jakarta.persistence.*;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * AI 积分购买订单（2026-11-30）
 *
 * <p>订单号前缀 {@code AIC}，微信支付回调按前缀分发到这里。
 * 入账幂等靠「UNPAID → PAID 原子 UPDATE」：影响 0 行即表示已处理过。
 */
@Data
@Entity
@Table(name = "lc_ai_credit_order")
public class AiCreditOrder {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true, length = 40)
    private String orderNo;

    @Column(nullable = false)
    private Long storeId;

    @Column(nullable = false, length = 30)
    private String packageKey;

    /** 应到账积分 */
    @Column(nullable = false)
    private Integer credits;

    /** 应付金额（分） */
    @Column(nullable = false)
    private Integer amountFen;

    /** UNPAID / PAID / CLOSED */
    @Column(nullable = false, length = 20)
    private String status = "UNPAID";

    @Column(length = 64)
    private String transactionId;

    private Long staffId;

    private LocalDateTime createdAt = LocalDateTime.now();

    private LocalDateTime paidAt;
}
