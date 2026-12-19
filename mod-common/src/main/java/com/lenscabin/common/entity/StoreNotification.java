package com.lenscabin.common.entity;

import jakarta.persistence.*;
import lombok.Data;
import java.time.LocalDateTime;

/**
 * 门店消息通知（站内信）
 */
@Data
@Entity
@Table(name = "lc_store_notification")
public class StoreNotification {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private Long storeId;

    @Column(length = 30)
    private String notifyType;      // SYSTEM / ORDER / APPOINTMENT / REPAIR / PROMOTION

    @Column(nullable = false, length = 200)
    private String title;

    @Column(columnDefinition = "TEXT")
    private String content;

    @Column(length = 200)
    private String targetUrl;       // 点击跳转链接

    private Boolean isRead = false;

    @Column(length = 50)
    private String targetUser;      // 目标用户(全员/指定店员)

    @Column(length = 20)
    private String status = "ACTIVE"; // ACTIVE / ARCHIVED

    private LocalDateTime createdAt = LocalDateTime.now();
}