package com.lenscabin.common.entity;

import jakarta.persistence.*;

import java.time.LocalDateTime;

/**
 * 用户 ↔ 微信 openid 绑定表（2026-11-17 新增，LC-MULTI-WX-1117）。
 *
 * <h3>为什么需要这张表</h3>
 * <p>{@code lc_user.openid} 是<b>单值列</b>，一个用户只能记一个微信。而现实中
 * 「同一个手机号绑了两个微信号」（本人小号 + 家人号 / 主号 + 备用号）很常见，
 * 需求明确要求：两个微信号在后台<b>合并显示为同一条会员记录</b>，
 * 但两个微信都能正常登录、看到同一份订单/积分/券。</p>
 *
 * <p>老逻辑的做法是「把新微信的 openid 覆盖到同一个 lc_user 上」，
 * 结果是<b>后登录的微信把先登录的微信踢下线</b>（先登录那个再打开就变成新用户，
 * 会员记录/订单都对不上）。本表把「一个用户 ↔ 多个微信」显式建模，
 * 登录时先查本表再回退老字段，老数据零迁移。</p>
 *
 * <h3>字段说明</h3>
 * <ul>
 *   <li>{@code openid}：微信小程序 openid，<b>全局唯一</b>（同一小程序内唯一），
 *       唯一键是幂等硬闸门：一个微信只能绑一个用户。</li>
 *   <li>{@code user_id}：指向 {@code lc_user.id}，该用户的全部业务数据都挂在这个 id 上。</li>
 *   <li>{@code mp_type}：区分来源小程序（微信 WECHAT / 抖音 DOUYIN），避免两个平台的
 *       openid 串号（两边 openid 命名空间不同，但值可能巧合相同）。</li>
 * </ul>
 */
@Entity
@Table(name = "lc_user_openid_bind",
        uniqueConstraints = @UniqueConstraint(name = "uk_mp_type_openid", columnNames = {"mp_type", "openid"}),
        indexes = {
                @Index(name = "idx_uob_user_id", columnList = "user_id"),
                @Index(name = "idx_uob_openid", columnList = "openid")
        })
public class UserOpenidBind {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** 指向 lc_user.id */
    @Column(name = "user_id", nullable = false)
    private Long userId;

    /** 小程序 openid */
    @Column(name = "openid", length = 100, nullable = false)
    private String openid;

    /** 来源平台：WECHAT / DOUYIN */
    @Column(name = "mp_type", length = 20, nullable = false)
    private String mpType = "WECHAT";

    /** 绑定来源：AUTHORIZE（授权登录时建立）/ MANUAL（后台手工） */
    @Column(name = "bind_source", length = 20)
    private String bindSource = "AUTHORIZE";

    @Column(name = "created_at")
    private LocalDateTime createdAt;

    @Column(name = "updated_at")
    private LocalDateTime updatedAt;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Long getUserId() { return userId; }
    public void setUserId(Long userId) { this.userId = userId; }
    public String getOpenid() { return openid; }
    public void setOpenid(String openid) { this.openid = openid; }
    public String getMpType() { return mpType; }
    public void setMpType(String mpType) { this.mpType = mpType; }
    public String getBindSource() { return bindSource; }
    public void setBindSource(String bindSource) { this.bindSource = bindSource; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
    public LocalDateTime getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(LocalDateTime updatedAt) { this.updatedAt = updatedAt; }
}
