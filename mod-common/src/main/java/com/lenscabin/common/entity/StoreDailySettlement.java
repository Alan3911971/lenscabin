package com.lenscabin.common.entity;

import jakarta.persistence.*;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * 门店日结单：按自然日汇总本店配镜订单实收与退款，确认无误后锁定，锁定后不可重算（需店长解锁并留原因）。
 * 汇总口径与数据报表一致：已支付订单按支付时间归属，退款取已通过/已完成的退款单按创建时间归属。
 */
@Data
@Entity
@Table(name = "lc_store_daily_settlement", uniqueConstraints = {
        @UniqueConstraint(name = "uk_settle_store_date", columnNames = {"store_id", "settle_date"})
})
public class StoreDailySettlement {

    public static final String STATUS_DRAFT = "DRAFT";
    public static final String STATUS_LOCKED = "LOCKED";

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private Long storeId;

    @Column(nullable = false)
    private LocalDate settleDate;

    @Column(length = 40)
    private String settleNo;

    private Integer orderCount = 0;

    /** 订单实收合计（未扣退款） */
    private BigDecimal totalAmount = BigDecimal.ZERO;

    /** 实收 = 订单实收合计 */
    private BigDecimal actualReceived = BigDecimal.ZERO;

    private Integer refundCount = 0;

    private BigDecimal refundAmount = BigDecimal.ZERO;

    /** 净收 = 实收 - 退款 */
    private BigDecimal netRevenue = BigDecimal.ZERO;

    private BigDecimal cashAmount = BigDecimal.ZERO;

    private BigDecimal wechatAmount = BigDecimal.ZERO;

    private BigDecimal alipayAmount = BigDecimal.ZERO;

    private BigDecimal otherAmount = BigDecimal.ZERO;

    private Integer prescriptionCount = 0;

    private Integer frameCount = 0;

    private Integer lensCount = 0;

    private Integer newMemberCount = 0;

    /** 当日提交的交接班次数 */
    private Integer handoverCount = 0;

    @Column(length = 20)
    private String status = STATUS_DRAFT;

    private Long lockedBy;

    @Column(length = 50)
    private String lockedByName;

    private LocalDateTime lockedAt;

    @Column(length = 500)
    private String unlockReason;

    @Column(length = 50)
    private String unlockedBy;

    private LocalDateTime unlockedAt;

    @Column(length = 20)
    private String createdBy = "MANUAL";

    private LocalDateTime createdAt = LocalDateTime.now();

    private LocalDateTime updatedAt = LocalDateTime.now();
}
