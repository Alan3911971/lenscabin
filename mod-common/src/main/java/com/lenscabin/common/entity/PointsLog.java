package com.lenscabin.common.entity;

import jakarta.persistence.*;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 会员积分流水
 * 表: lc_points_log（余额存 lc_store_member.points）
 *
 * @author reasonix
 * @since 2026-08-17
 */
@Data
@Entity
@Table(name = "lc_points_log")
public class PointsLog {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private Long memberId;

    @Column(nullable = false)
    private Long storeId;

    /** EARN / USE / EXPIRE / ADJUST */
    @Column(length = 20)
    private String changeType;

    /** 变动积分（正=增加，负=扣减） */
    @Column(nullable = false)
    private Integer changeAmount;

    /** 变动后余额 */
    private Integer balanceAfter;

    /** 业务类型: order/register/checkin/manual */
    @Column(length = 30)
    private String bizType;

    /** 关联业务 ID */
    private Long bizId;

    @Column(length = 200)
    private String remark;

    @Column(updatable = false)
    private LocalDateTime createdAt = LocalDateTime.now();
}
