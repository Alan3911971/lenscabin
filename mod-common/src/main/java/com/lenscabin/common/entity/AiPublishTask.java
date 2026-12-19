package com.lenscabin.common.entity;

import jakarta.persistence.*;
import lombok.Data;
import java.time.LocalDateTime;

/**
 * 模拟人工发布任务（agent浏览器自动执行：上传→填表→待确认→发布→回写状态）
 */
@Data
@Entity
@Table(name = "lc_ai_publish_task")
public class AiPublishTask {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "task_id", length = 32, nullable = false)
    private String taskId;

    @Column(name = "store_id", nullable = false)
    private Long storeId;

    @Column(length = 20, nullable = false)
    private String platform;

    /** 同一平台可绑多个账号：这里记录实际发布用的那个账号 ID（旧数据为空） */
    @Column(name = "account_id", length = 64)
    private String accountId;

    /** 账号备注名（如「门店主号」），便于区分同平台的多个号 */
    @Column(name = "account_name", length = 100)
    private String accountName;

    @Column(name = "video_url", length = 500, nullable = false)
    private String videoUrl;

    @Column(length = 200, nullable = false)
    private String title;

    @Column(columnDefinition = "TEXT")
    private String description;

    @Column(length = 20, nullable = false)
    private String status = "PENDING";

    @Column(columnDefinition = "TEXT")
    private String result;

    @Column(name = "created_at", updatable = false)
    private LocalDateTime createdAt = LocalDateTime.now();

    @Column(name = "updated_at")
    private LocalDateTime updatedAt = LocalDateTime.now();

    @PrePersist
    public void prePersist() {
        if (createdAt == null) createdAt = LocalDateTime.now();
        if (updatedAt == null) updatedAt = LocalDateTime.now();
    }

    @PreUpdate
    public void preUpdate() {
        updatedAt = LocalDateTime.now();
    }
}
