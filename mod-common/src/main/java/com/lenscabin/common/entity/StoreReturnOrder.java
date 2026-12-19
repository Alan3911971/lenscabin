package com.lenscabin.common.entity;

import jakarta.persistence.*;
import lombok.Data;
import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 退换货单 (PH1-20 §3)
 * 状态机: PENDING →(MANAGER审核)→ APPROVED / REJECTED; APPROVED → REFUNDED(退款) / DONE(换货)。
 * ORIGINAL 原路退款真实渠道依赖 P1-8 商户号(blocked), 一期置 REFUNDING 记账待退。
 */
@Data
@Entity
@Table(name = "lc_return_order")
public class StoreReturnOrder {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 32)
    private String returnNo;             // 退单号 T+yyyyMMdd+4位序号

    @Column(nullable = false)
    private Long storeId;                // 门店ID

    @Column(nullable = false)
    private Long orderId;                // 原配镜单

    private Long memberId;               // 会员ID

    @Column(nullable = false, length = 10)
    private String returnType;           // REFUND仅退款 / RETURN退货退款 / EXCHANGE换货

    @Column(nullable = false, length = 20)
    private String reason;               // QUALITY质量 / PRESCRIPTION度数不适 / STYLE款式 / PRICE差价 / OTHER

    @Column(length = 500)
    private String reasonDetail;         // 补充说明

    @Column(nullable = false, precision = 10, scale = 2)
    private BigDecimal refundAmount;     // 退款金额(≤原单实付-已退总额)

    @Column(length = 20)
    private String refundMethod = "ORIGINAL"; // ORIGINAL原路 / CASH现金 / WALLET会员钱包

    @Column(length = 20)
    private String status = "PENDING";   // PENDING / APPROVED / REJECTED / REFUNDING / REFUNDED / DONE / CANCELLED

    @Column(nullable = false)
    private Long applyBy;                // 申请店员ID

    @Column(length = 50)
    private String applyByName;          // 申请店员姓名

    private Long auditBy;                // 审核人(MANAGER)
    @Column(length = 50)
    private String auditByName;
    @Column(length = 500)
    private String auditNote;            // 审核备注
    private LocalDateTime auditedAt;     // 审核时间
    private LocalDateTime refundedAt;    // 退款时间

    private Long newOrderId;             // 换货生成的新单

    private LocalDateTime createdAt = LocalDateTime.now();
    private LocalDateTime updatedAt = LocalDateTime.now();

    @PreUpdate
    public void preUpdate() { this.updatedAt = LocalDateTime.now(); }
}
