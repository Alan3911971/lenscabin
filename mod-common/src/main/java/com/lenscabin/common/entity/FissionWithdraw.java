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
    @Column(length=20) private String status = "PENDING";
    @Column(length=20) private String payMethod = "WECHAT";
    @Column(length=100) private String payAccount;
    @Column(length=500) private String auditRemark;
    private LocalDateTime paidAt;
    private LocalDateTime createdAt = LocalDateTime.now();
}
