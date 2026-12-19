package com.lenscabin.common.entity;

import jakarta.persistence.*;
import lombok.Data;
import java.time.LocalDateTime;

/**
 * 视频分发任务
 *
 * 将门店内容（图文/视频）分发到外部平台的任务记录。
 * 支持自动分发和手动分发，跟踪各平台发布状态。
 */
@Data
@Entity
@Table(name = "lc_video_publish_task", indexes = {
    @Index(name = "idx_pub_content", columnList = "contentId"),
    @Index(name = "idx_pub_platform", columnList = "platform,status")
})
public class VideoPublishTask {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private Long storeId;

    /** 关联的内容ID（lc_store_content） */
    @Column(nullable = false)
    private Long contentId;

    /** 内容标题（冗余，方便列表显示） */
    @Column(length = 200)
    private String contentTitle;

    /** 目标平台 */
    @Column(nullable = false, length = 30)
    private String platform;

    /** 视频文件URL或本地路径 */
    @Column(length = 1000)
    private String videoUrl;

    /** 封面图URL */
    @Column(length = 500)
    private String coverUrl;

    /** 发布文案 */
    @Column(columnDefinition = "TEXT")
    private String description;

    /** 话题标签（逗号分隔） */
    @Column(length = 500)
    private String hashtags;

    /**
     * 任务状态
     * PENDING   - 待发布
     * PUBLISHING - 发布中
     * SUCCESS   - 发布成功
     * FAILED    - 发布失败
     * SCHEDULED - 定时发布
     */
    @Column(nullable = false, length = 20)
    private String status = "PENDING";

    /** 平台返回的发布ID/视频ID */
    @Column(length = 200)
    private String platformItemId;

    /** 平台返回的发布URL */
    @Column(length = 1000)
    private String platformUrl;

    /** 错误信息 */
    @Column(columnDefinition = "TEXT")
    private String errorMessage;

    /** 播放量 */
    private int viewCount = 0;

    /** 点赞数 */
    private int likeCount = 0;

    /** 评论数 */
    private int commentCount = 0;

    /** 分享数 */
    private int shareCount = 0;

    /** 定时发布时间（null=立即） */
    private LocalDateTime scheduledAt;

    /** 发布时间 */
    private LocalDateTime publishedAt;

    /** 最后同步统计数据时间 */
    private LocalDateTime lastSyncAt;

    @Column(nullable = false, updatable = false)
    private LocalDateTime createdAt = LocalDateTime.now();

    private LocalDateTime updatedAt = LocalDateTime.now();

    @PreUpdate
    public void preUpdate() { this.updatedAt = LocalDateTime.now(); }
}
