package com.lenscabin.common.entity;

import jakarta.persistence.*;
import lombok.Data;
import java.time.LocalDateTime;

/**
 * 通知模板 (PH1-17/PH1-21) — lc_notification_template
 * code 唯一; title_tpl/content_tpl 支持 {var} 占位。
 */
@Data
@Entity
@Table(name = "lc_notification_template")
public class NotificationTemplate {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 20)
    private String type;                // SYSTEM/ORDER/FOLLOW/PICKUP/REPAIR/MARKETING/SETTLEMENT

    @Column(nullable = false, length = 50, unique = true)
    private String code;                // PICKUP_ARRIVED/REPAIR_DONE/RETURN_RESULT/SETTLEMENT_DONE/STOCK_LOW...

    @Column(nullable = false, length = 100)
    private String titleTpl;

    @Column(nullable = false, length = 1000)
    private String contentTpl;

    @Column(length = 20)
    private String channel = "INBOX";

    private Integer enabled = 1;

    private LocalDateTime createdAt = LocalDateTime.now();
}
