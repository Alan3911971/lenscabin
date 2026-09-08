package com.lenscabin.common.entity;

import jakarta.persistence.*;
import lombok.Data;
import java.time.LocalDateTime;

/**
 * 门店通知中心 (PH1-17/PH1-21) — lc_notification
 * 取代早期简化版 StoreNotification(lc_store_notification), 保留旧表兼容。
 */
@Data
@Entity
@Table(name = "lc_notification")
public class StoreNotify {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private Long storeId;               // 门店级通知;0=平台级

    private Long userId;                // 指定接收店员;NULL=门店全员可见

    @Column(nullable = false, length = 20)
    private String type;                // SYSTEM/ORDER/FOLLOW/PICKUP/REPAIR/MARKETING/SETTLEMENT

    @Column(nullable = false, length = 100)
    private String title;

    @Column(nullable = false, length = 1000)
    private String content;

    @Column(length = 20)
    private String refType;             // 关联单据类型: spectacle_order/repair_order/return_order

    private Long refId;                 // 关联单据ID(点击跳转)

    @Column(length = 20)
    private String channel = "INBOX";   // INBOX站内/SMS短信/WECHAT微信(后两者一期占位)

    @Column(length = 20)
    private String sendStatus = "SENT"; // SENT已发(站内即达)/PENDING_CHANNEL/FAILED

    private Integer readFlag = 0;       // 0未读/1已读

    private LocalDateTime readAt;

    private LocalDateTime createdAt = LocalDateTime.now();
}
