package com.lenscabin.common.entity;

import jakarta.persistence.*;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 分享有礼 —「好友首次购买」奖励（2026-11-17，LC-SHARE-FIRSTBUY-1117）。
 *
 * <p>规则：被邀请人（通过分享链接进来的人）<b>首次购买</b>（首单支付成功）后，
 * 分享人获得一张 ¥30 优惠券。</p>
 *
 * <h3>与授权奖励的关系</h3>
 * <p>两类奖励是<b>并行</b>的，各自有独立表和独立幂等键：</p>
 * <ul>
 *   <li>{@code lc_share_invite_reward}：好友<b>授权登录</b>成功 → 分享人得 ¥10 券；</li>
 *   <li>{@code lc_share_purchase_reward}（本表）：好友<b>首次购买</b>成功 → 分享人得 ¥30 券。</li>
 * </ul>
 * <p>两者用不同的唯一键（授权奖励是 {@code (inviter, invitee)}，本表也是
 * {@code (inviter, invitee)} 但在<b>不同的表</b>），所以同一对邀请关系
 * 可以各拿一次 ¥10 + ¥30，互不干扰，也各自幂等。</p>
 *
 * <h3>幂等硬闸门</h3>
 * <p>唯一键 {@code uk_inviter_invitee (inviter_id, invitee_id)} —— 同一个被邀请人
 * 只能给同一个分享人贡献<b>一次</b>首购奖励；第二单、第三单都不再发。</p>
 */
@Entity
@Table(name = "lc_share_purchase_reward",
        uniqueConstraints = @UniqueConstraint(name = "uk_inviter_invitee",
                columnNames = {"inviter_id", "invitee_id"}))
public class SharePurchaseReward {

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

    /** 触发奖励的订单（好友的首单）：lc_spectacle_order.id */
    private Long orderId;

    /** 券模板ID */
    @Column(nullable = false)
    private Long couponId;

    /** 发出去的券记录ID（lc_coupon_record.id） */
    @Column(nullable = false)
    private Long couponRecordId;

    @Column(precision = 10, scale = 2)
    private BigDecimal rewardAmount;

    /** ISSUED / REVOKED */
    @Column(length = 20)
    private String status = "ISSUED";

    private LocalDateTime createdAt = LocalDateTime.now();

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Long getStoreId() { return storeId; }
    public void setStoreId(Long storeId) { this.storeId = storeId; }
    public Long getInviterId() { return inviterId; }
    public void setInviterId(Long inviterId) { this.inviterId = inviterId; }
    public Long getInviteeId() { return inviteeId; }
    public void setInviteeId(Long inviteeId) { this.inviteeId = inviteeId; }
    public Long getOrderId() { return orderId; }
    public void setOrderId(Long orderId) { this.orderId = orderId; }
    public Long getCouponId() { return couponId; }
    public void setCouponId(Long couponId) { this.couponId = couponId; }
    public Long getCouponRecordId() { return couponRecordId; }
    public void setCouponRecordId(Long couponRecordId) { this.couponRecordId = couponRecordId; }
    public BigDecimal getRewardAmount() { return rewardAmount; }
    public void setRewardAmount(BigDecimal rewardAmount) { this.rewardAmount = rewardAmount; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
}
