package com.lenscabin.common.entity;

import jakarta.persistence.*;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 分享拉新奖励台账（2026-11-17 新增）。
 *
 * <p>业务规则：老用户在小程序把页面分享给好友 → 好友点开并「授权登录成功」（手机号绑定完成）
 * → 分享人获得一张 ¥10 无门槛券。</p>
 *
 * <p>为什么单独建台账而不是只写 {@code lc_coupon_record}：
 * 券记录表只有「谁有券」，没有「因为谁得的券」。没有这层关系，
 * 同一个被邀请人重复授权（换手机号/清缓存重登/并发回调）就会无限发券。
 * 本表 {@code (inviter_id, invitee_id)} 唯一键是发放幂等的唯一硬闸门，
 * 应用层先查一次只是为了让正常路径不去撞索引。</p>
 *
 * <p>注意：site-api 生产是 {@code ddl-auto=validate}，本表必须在发版前用 SQL 建好，
 * 否则启动即失败（不是自动建表）。</p>
 */
@Data
@Entity
@Table(name = "lc_share_invite_reward")
public class ShareInviteReward {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private Long storeId;

    /** 分享人（发券对象）用户ID */
    @Column(nullable = false)
    private Long inviterId;

    /** 被邀请人用户ID */
    @Column(nullable = false)
    private Long inviteeId;

    /** 券模板ID */
    @Column(nullable = false)
    private Long couponId;

    /** 实际发出去的券记录ID（lc_coupon_record.id） */
    @Column(nullable = false)
    private Long couponRecordId;

    @Column(precision = 10, scale = 2)
    private BigDecimal rewardAmount;

    /** ISSUED / REVOKED */
    @Column(length = 20)
    private String status = "ISSUED";

    private LocalDateTime createdAt = LocalDateTime.now();
}
