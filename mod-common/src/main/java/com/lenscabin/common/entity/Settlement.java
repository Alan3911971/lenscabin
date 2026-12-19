package com.lenscabin.common.entity;
import jakarta.persistence.*; import lombok.Data; import java.math.BigDecimal; import java.time.LocalDateTime;
@Data @Entity @Table(name = "lc_settlement")
public class Settlement {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
    @Column(nullable=false) private Long storeId; private Long factoryId;
    @Column(length=50) private String settlementNo; @Column(length=20) private String settlementType; // STORE / FACTORY / PLATFORM
    @Column(precision=12,scale=2) private BigDecimal totalAmount; @Column(precision=12,scale=2) private BigDecimal paidAmount;
    @Column(length=20) private String status="PENDING"; private String period; // 2026-07
    private LocalDateTime createdAt=LocalDateTime.now(); private LocalDateTime paidAt;
    // ===== 297分红结算扩展字段 =====
    @Column(precision=12,scale=2) private BigDecimal orderAmount; // 订单总金额
    @Column(precision=12,scale=2) private BigDecimal commissionRate; // 佣金比例
    @Column(precision=12,scale=2) private BigDecimal commissionAmount; // 佣金金额
    @Column(precision=12,scale=2) private BigDecimal platformFee; // 平台服务费
    @Column(precision=12,scale=2) private BigDecimal netAmount; // 净结算金额
    @Column(columnDefinition="TEXT") private String orderIds; // 关联订单ID列表（JSON）
    @Column(columnDefinition="TEXT") private String remark; // 备注
    private Integer orderCount; // 订单数量
    @Column(length=50) private String createdBy; // 创建人
    @Column(length=50) private String paidBy; // 支付人
}
