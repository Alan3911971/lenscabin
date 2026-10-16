package com.lenscabin.common.entity;
import jakarta.persistence.*;
import lombok.Data;
import java.math.BigDecimal;
import java.time.LocalDateTime;
/** 297提现申请 */
@Data @Entity @Table(name = "lc_fission_withdraw")
public class FissionWithdraw {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
    @Column(nullable=false) private Long userId;
    @Column(nullable=false) private Long storeId;
    @Column(nullable=false) private Long planId;
    @Column(nullable=false, precision=10, scale=2) private BigDecimal amount;
    /** 提现手续费（1.3%，从申请金额中扣除，实际到账 = amount - feeAmount） */
    @Column(precision=10, scale=2) private BigDecimal feeAmount = BigDecimal.ZERO;
    @Column(length=20) private String status = "PENDING";
    @Column(length=20) private String payMethod = "WECHAT";
    @Column(length=100) private String payAccount;
    @Column(length=500) private String auditRemark;
    private LocalDateTime paidAt;
    private LocalDateTime createdAt = LocalDateTime.now();

    // ===== 新版「商家转账」(transfer-bills 用户确认收款模式) 闭环字段 =====
    /** WAIT_USER_CONFIRM 时微信返回，前端 JSAPI 拉起确认收款页使用 */
    @Column(columnDefinition = "TEXT") private String packageInfo;
    /** 收款人真实姓名（仅记录，敏感字段已用平台证书加密上送微信，此处不存明文密文） */
    @Column(length = 64) private String realName;
    /** 商户转账单号（out_bill_no），回调据此幂等更新 */
    @Column(length = 64) private String outBillNo;
    /** 微信转账单号（transfer_bill_no） */
    @Column(length = 64) private String transferBillNo;
}
