package com.lenscabin.common.entity;

import jakarta.persistence.*;
import lombok.Data;
import java.time.LocalDateTime;

/**
 * 多平台分发账号配置
 *
 * 存储各视频/社交平台的 API 凭证。
 * 平台: DOUYIN(抖音), KUAISHOU(快手), XIAOHONGSHU(小红书), BILIBILI(B站), WECHAT_VIDEO(视频号)
 */
@Data
@Entity
@Table(name = "lc_platform_account", uniqueConstraints = {
    @UniqueConstraint(columnNames = {"storeId", "platform"})
})
public class PlatformAccount {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private Long storeId;

    /** 平台标识: DOUYIN, KUAISHOU, XIAOHONGSHU, BILIBILI, WECHAT_VIDEO */
    @Column(nullable = false, length = 30)
    private String platform;

    /** 平台显示名称 */
    @Column(length = 100)
    private String platformName;

    /** 账号昵称 */
    @Column(length = 100)
    private String accountName;

    /** 账号头像URL */
    @Column(length = 500)
    private String avatarUrl;

    /** App ID / Client ID */
    @Column(length = 200)
    private String appId;

    /** App Secret / Client Secret */
    @Column(length = 500)
    private String appSecret;

    /** Access Token（可刷新） */
    @Column(length = 1000)
    private String accessToken;

    /** Refresh Token */
    @Column(length = 500)
    private String refreshToken;

    /** Token 过期时间 */
    private LocalDateTime tokenExpiresAt;

    /** 是否启用 */
    @Column(length = 20)
    private String status = "ACTIVE";  // ACTIVE, DISABLED

    /** 今日已发布次数（用于频控） */
    private int todayPublishCount = 0;

    /** 每日发布上限 */
    private int dailyLimit = 10;

    private LocalDateTime createdAt = LocalDateTime.now();
    private LocalDateTime updatedAt = LocalDateTime.now();

    @PreUpdate
    public void preUpdate() { this.updatedAt = LocalDateTime.now(); }
}
