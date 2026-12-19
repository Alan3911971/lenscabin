package com.lenscabin.common.entity;

import jakarta.persistence.*;
import lombok.Data;
import java.time.LocalDateTime;

/**
 * 微信营销 Agent：群发结果明细（lc_wx_send_log），用于去重与进度统计
 */
@Data
@Entity
@Table(name = "lc_wx_send_log")
public class WxSendLog {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "store_id", nullable = false)
    private Long storeId;

    @Column(name = "account_id", nullable = false)
    private Long accountId;

    @Column(name = "task_id")
    private Long taskId;

    @Column(name = "contact_name", length = 200)
    private String contactName;

    @Column(name = "group_name", length = 100)
    private String groupName;

    @Column(name = "status", length = 20)
    private String status;

    private LocalDateTime sentAt;
    private LocalDateTime createdAt = LocalDateTime.now();
    private LocalDateTime updatedAt = LocalDateTime.now();

    @PreUpdate
    public void preUpdate() { this.updatedAt = LocalDateTime.now(); }
}
