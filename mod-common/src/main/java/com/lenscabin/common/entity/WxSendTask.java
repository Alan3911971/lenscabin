package com.lenscabin.common.entity;

import jakarta.persistence.*;
import lombok.Data;
import java.time.LocalDateTime;

/**
 * 微信营销 Agent：群发任务（lc_wx_send_task）
 */
@Data
@Entity
@Table(name = "lc_wx_send_task")
public class WxSendTask {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "store_id", nullable = false)
    private Long storeId;

    @Column(name = "account_id", nullable = false)
    private Long accountId;

    @Column(name = "target_type", length = 20, nullable = false)
    private String targetType = "GROUP_CONTACT";

    @Column(name = "group_filter", length = 500)
    private String groupFilter;

    @Column(name = "content", columnDefinition = "TEXT")
    private String content;

    @Column(name = "status", length = 20)
    private String status = "PENDING";

    /** 已发送条数 */
    @Column(name = "progress")
    private Integer progress = 0;

    /** 每轮上限（去重分批用） */
    @Column(name = "round_limit")
    private Integer roundLimit;

    private LocalDateTime finishedAt;
    private LocalDateTime createdAt = LocalDateTime.now();
    private LocalDateTime updatedAt = LocalDateTime.now();

    @PreUpdate
    public void preUpdate() { this.updatedAt = LocalDateTime.now(); }
}
