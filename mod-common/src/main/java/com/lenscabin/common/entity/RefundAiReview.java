package com.lenscabin.common.entity;

import jakarta.persistence.*;
import lombok.Data;
import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 退款 AI 初审记录（LC-REFUND 完整版）
 *
 * C 端提交退费申请后，AI 自动校验订单资格/承诺/金额/运费，产出初审意见：
 *   PASS   → 转人工复核（资格齐全）
 *   REVIEW → 存疑，人工重点审核
 *   REJECT → 明显不符，拒绝并说明原因
 * 最终退款金额确认与执行必须由人工完成（AI 只初审，绝不终审）。
 */
@Data
@Entity
@Table(name = "lc_refund_ai_review",
       indexes = {
           @Index(name = "idx_rai_refund", columnList = "refundId"),
           @Index(name = "idx_rai_store", columnList = "storeId")
       })
public class RefundAiReview {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private Long storeId;

    /** 关联退换货单 lc_store_refund.id */
    @Column(nullable = false)
    private Long refundId;

    private Long orderId;
    @Column(length = 50)
    private String orderNo;

    @Column(length = 100)
    private String customerName;
    @Column(length = 20)
    private String customerPhone;

    // ── AI 资格校验结果 ──
    private Boolean orderExists;      // 订单是否存在
    @Column(length = 20)
    private String orderStatus;       // 订单状态 PENDING/PAID/SHIPPED/DELIVERED/CANCELLED
    private Boolean paid;             // 是否已支付（未支付不受理）
    private Boolean withinTime;       // 是否在售后时效内（30天，不满意就退承诺覆盖）
    private Boolean isBundle;         // 是否镜架+镜片组合套餐（配镜订单）
    private Boolean amountOk;         // 申请金额是否在订单金额范围内

    @Column(precision = 10, scale = 2)
    private BigDecimal orderAmount;        // 订单实付金额
    @Column(precision = 10, scale = 2)
    private BigDecimal shippingDeduct;     // 退货运费扣减（套餐退费需承担运费，由人工确认）
    @Column(precision = 10, scale = 2)
    private BigDecimal suggestRefundAmount; // AI 建议退费金额

    @Column(length = 50)
    private String reasonCategory;    // 原因归类：质量问题/不满意/发错货/其他

    @Column(length = 20)
    private String conclusion;        // PASS / REVIEW / REJECT
    @Column(columnDefinition = "TEXT")
    private String suggestion;        // 初审建议说明

    // ── 人工终审结果 ──
    @Column(length = 50)
    private String reviewedBy;        // 审核人
    private LocalDateTime reviewedAt;
    @Column(length = 20)
    private String auditConclusion;   // APPROVE / REJECT
    @Column(columnDefinition = "TEXT")
    private String auditRemark;       // 人工审核备注
    private Boolean refundExecuted;   // 退款是否已执行

    private LocalDateTime createdAt = LocalDateTime.now();
}
