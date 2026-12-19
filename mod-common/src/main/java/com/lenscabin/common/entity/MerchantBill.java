package com.lenscabin.common.entity;

import jakarta.persistence.*;
import lombok.Data;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * 商家年费账单
 *
 * 每年自动生成或手动创建，跟踪商家的系统使用费。
 * 支持批量生成、在线支付、逾期标记。
 */
@Data
@Entity
@Table(name = "lc_merchant_bill", indexes = {
    @Index(name = "idx_bill_merchant", columnList = "merchantId"),
    @Index(name = "idx_bill_status", columnList = "status"),
    @Index(name = "idx_bill_year", columnList = "merchantId,billYear")
})
public class MerchantBill {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private Long merchantId;

    /** 账单年份，如 2026 */
    @Column(nullable = false)
    private int billYear;

    /**
     * 账单类型
     * ANNUAL_FEE  - 年费
     * SETUP_FEE   - 开通费
     * ADDON       - 增值服务
     */
    @Column(nullable = false, length = 30)
    private String billType = "ANNUAL_FEE";

    /** 账单金额 */
    @Column(nullable = false, precision = 12, scale = 2)
    private BigDecimal amount;

    /** 已付金额 */
    @Column(nullable = false, precision = 12, scale = 2)
    private BigDecimal paidAmount = BigDecimal.ZERO;

    /**
     * 状态
     * UNPAID    - 未支付
     * PAID      - 已支付
     * OVERDUE   - 逾期
     * CANCELLED - 已取消
     * PARTIAL   - 部分支付
     */
    @Column(nullable = false, length = 20)
    private String status = "UNPAID";

    /** 截止日期 */
    private LocalDate dueDate;

    /** 付款时间 */
    private LocalDateTime paidAt;

    /** 支付方式：ALIPAY, WECHAT, BANK_TRANSFER, MANUAL */
    @Column(length = 30)
    private String paymentMethod;

    /** 支付凭证（转账截图/交易号） */
    @Column(length = 500)
    private String paymentVoucher;

    /** 备注 */
    @Column(length = 500)
    private String remark;

    @Column(nullable = false, updatable = false)
    private LocalDateTime createdAt = LocalDateTime.now();

    private LocalDateTime updatedAt = LocalDateTime.now();

    @PreUpdate
    public void preUpdate() {
        this.updatedAt = LocalDateTime.now();
    }
}
