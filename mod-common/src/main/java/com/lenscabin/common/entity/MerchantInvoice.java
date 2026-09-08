package com.lenscabin.common.entity;

import jakarta.persistence.*;
import lombok.Data;
import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 商家发票
 *
 * 基于已支付的账单申请开具发票。
 * 发票类型：普通发票/专用发票，电子票/纸质票。
 */
@Data
@Entity
@Table(name = "lc_merchant_invoice", indexes = {
    @Index(name = "idx_inv_bill", columnList = "billId"),
    @Index(name = "idx_inv_merchant", columnList = "merchantId"),
    @Index(name = "idx_inv_no", columnList = "invoiceNo")
})
public class MerchantInvoice {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private Long billId;

    @Column(nullable = false)
    private Long merchantId;

    /** 发票号码（唯一，自动生成） */
    @Column(length = 50)
    private String invoiceNo;

    /** 发票类型：NORMAL(普票), SPECIAL(专票) */
    @Column(nullable = false, length = 20)
    private String invoiceType = "NORMAL";

    /** 发票抬头 */
    @Column(nullable = false, length = 200)
    private String title;

    /** 税号 */
    @Column(length = 50)
    private String taxId;

    /** 公司地址（专票需要） */
    @Column(length = 200)
    private String companyAddress;

    /** 公司电话（专票需要） */
    @Column(length = 50)
    private String companyPhone;

    /** 开户行 */
    @Column(length = 100)
    private String bankName;

    /** 银行账号 */
    @Column(length = 50)
    private String bankAccount;

    /** 发票金额 */
    @Column(nullable = false, precision = 12, scale = 2)
    private BigDecimal amount;

    /** 税率（如 0.06 表示6%） */
    @Column(precision = 5, scale = 4)
    private BigDecimal taxRate = BigDecimal.valueOf(0.06);

    /** 税额 */
    @Column(precision = 12, scale = 2)
    private BigDecimal taxAmount;

    /**
     * 状态
     * PENDING  - 待开具
     * ISSUED   - 已开具
     * CANCELLED - 已作废
     */
    @Column(nullable = false, length = 20)
    private String status = "PENDING";

    /** 电子发票文件URL */
    @Column(length = 500)
    private String fileUrl;

    /** 收件邮箱（电子票） */
    @Column(length = 100)
    private String email;

    /** 备注 */
    @Column(length = 500)
    private String remark;

    /** 开具时间 */
    private LocalDateTime issuedAt;

    @Column(nullable = false, updatable = false)
    private LocalDateTime createdAt = LocalDateTime.now();

    private LocalDateTime updatedAt = LocalDateTime.now();

    @PreUpdate
    public void preUpdate() {
        this.updatedAt = LocalDateTime.now();
    }
}
