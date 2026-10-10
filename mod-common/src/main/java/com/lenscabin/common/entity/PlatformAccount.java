package com.lenscabin.common.entity;

import jakarta.persistence.*;
import lombok.Data;
import java.time.LocalDateTime;

/**
 * 门店自媒体平台账号绑定
 * <p>抖音/快手/小红书/B站/头条/视频号，用于内容发布前检测可用平台。</p>
 */
@Data
@Entity
/**
 * 唯一键必须带上 account_key（2026-10-10 修复）：
 * 生产库里原来只有 (store_id, platform) 两列唯一，导致同一平台绑定第二个账号时
 * 插入报 Duplicate entry '1-DOUYIN' for key 'uk_platform' → 回调 500、账号绑不上。
 * 这里显式声明三列约束，保证实体定义与生产库索引一致（ddl-auto=update 时也不会再建旧的双列索引）。
 */
@Table(name = "lc_platform_account",
       uniqueConstraints = @UniqueConstraint(name = "uk_platform",
                                             columnNames = {"store_id", "platform", "account_key"}))
public class PlatformAccount {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private Long storeId;

    @Column(nullable = false, length = 30)
    private String platform;   // DOUYIN/KUAISHOU/XIAOHONGSHU/BILIBILI/TOUTIAO/CHANNELS

    @Column(length = 100)
    private String platformName;

    /**
     * 多账户标识（2026-10-10）：同一门店同一平台下区分不同账号。
     * <p>'default' = 主号（历史数据迁移值，读取时 null 也按 default 处理）。
     * 与扫码脚本的 slot 约定：slot = 平台名（default 时）或 平台名__accountKey。</p>
     */
    @Column(name = "account_key", length = 60)
    private String accountKey = "default";

    @Column(nullable = false, length = 200)
    private String accountName;

    @Column(length = 200)
    private String appId;

    @Column(length = 300)
    private String appSecret;

    @Column(length = 1000)
    private String accessToken;

    @Column(length = 20)
    private String status = "ACTIVE";   // ACTIVE / UNBOUND

    /** 每日发布上限 */
    @Column(name = "daily_limit")
    private Integer dailyLimit = 10;

    /** 今日已发布数 */
    @Column(name = "today_publish_count")
    private Integer todayPublishCount = 0;

    @Column(length = 500)
    private String remark;

    private LocalDateTime bindAt;
    private LocalDateTime unbindAt;

    /** 最后运行时间（发布/心跳），连续7天未运行则登录态过期需重新扫码 */
    private LocalDateTime lastActiveAt;
    private LocalDateTime createdAt = LocalDateTime.now();
    private LocalDateTime updatedAt = LocalDateTime.now();

    @PreUpdate
    public void preUpdate() { this.updatedAt = LocalDateTime.now(); }
}
