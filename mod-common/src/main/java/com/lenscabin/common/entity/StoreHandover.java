package com.lenscabin.common.entity;

import jakarta.persistence.*;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 门店交接班单（收银交接）。
 * 一条记录 = 一个班次的收款快照：交班人提交时把当班区间的订单/退款汇总固化下来，接班人清点现金后确认。
 * 状态：OPEN 待接班确认 / CONFIRMED 已接班 / REJECTED 被驳回（当班订单并入下一次交接）。
 */
@Data
@Entity
@Table(name = "lc_store_handover")
public class StoreHandover {

    /** 待接班确认 */
    public static final String STATUS_OPEN = "OPEN";
    /** 接班人已确认 */
    public static final String STATUS_CONFIRMED = "CONFIRMED";
    /** 接班人驳回，需重新交班 */
    public static final String STATUS_REJECTED = "REJECTED";

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private Long storeId;

    @Column(length = 40)
    private String handoverNo;

    private Long handoverStaffId;

    @Column(length = 50)
    private String handoverStaffName;

    private Long takeoverStaffId;

    @Column(length = 50)
    private String takeoverStaffName;

    /** 当班开始：上一张有效交接单的交班时间 */
    private LocalDateTime shiftStart;

    /** 当班结束（提交交班的时间） */
    private LocalDateTime shiftEnd;

    private Integer orderCount = 0;

    /** 实收合计（已支付订单实付金额，未扣退款） */
    private BigDecimal totalRevenue = BigDecimal.ZERO;

    private BigDecimal cashAmount = BigDecimal.ZERO;

    private BigDecimal wechatAmount = BigDecimal.ZERO;

    private BigDecimal alipayAmount = BigDecimal.ZERO;

    private BigDecimal otherAmount = BigDecimal.ZERO;

    private Integer refundCount = 0;

    private BigDecimal refundAmount = BigDecimal.ZERO;

    /** 净收 = 实收合计 - 退款 */
    private BigDecimal netRevenue = BigDecimal.ZERO;

    private Integer prescriptionCount = 0;

    private Integer frameCount = 0;

    private Integer lensCount = 0;

    private Integer newMemberCount = 0;

    /** 接班人清点的现金 */
    private BigDecimal cashCounted;

    /** 清点现金 - 账面现金 */
    private BigDecimal cashDifference;

    @Column(length = 20)
    private String status = STATUS_OPEN;

    /** 1 = 交班人与接班人为同一人 */
    private Integer selfConfirmed = 0;

    @Column(length = 500)
    private String handoverNote;

    @Column(length = 500)
    private String rejectReason;

    private LocalDateTime createdAt = LocalDateTime.now();

    private LocalDateTime confirmedAt;
}
