package com.lenscabin.common.entity;

import jakarta.persistence.*;
import lombok.Data;
import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 支付记录 - 微信/支付宝支付流水
 */
@Data
@Entity
@Table(name = "lc_payment_record")
public class PaymentRecord {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** 关联站点 */
    @Column(nullable = false)
    private Long siteId;

    /** 关联订单 */
    @Column(nullable = false)
    private Long orderId;

    /** 商户订单号 (out_trade_no) */
    @Column(nullable = false, unique = true, length = 64)
    private String outTradeNo;

    /** 支付平台: WECHAT / ALIPAY */
    @Column(nullable = false, length = 20)
    private String platform;

    /** 支付金额 */
    @Column(nullable = false, precision = 10, scale = 2)
    private BigDecimal amount;

    /** 商品描述 */
    @Column(length = 100)
    private String description;

    /** 支付状态: CREATED / PAID / CLOSED / REFUNDED */
    @Column(nullable = false, length = 20)
    private String status = "CREATED";

    /** 微信/支付宝交易号 */
    @Column(length = 64)
    private String transactionId;

    /** 票据号 */
    @Column(length = 100)
    private String ticketNo;

    /** QR码URL (Native支付) */
    @Column(length = 2000)
    private String codeUrl;

    /** 支付完成时间 */
    private LocalDateTime paidAt;

    /** 通知原始数据 */
    @Column(columnDefinition = "TEXT")
    private String notifyRaw;

    /** 回调域名 (商户独立域名) */
    @Column(length = 200)
    private String notifyHost;

    private LocalDateTime createdAt = LocalDateTime.now();
    private LocalDateTime updatedAt = LocalDateTime.now();

    @PreUpdate
    public void preUpdate() { this.updatedAt = LocalDateTime.now(); }
}
