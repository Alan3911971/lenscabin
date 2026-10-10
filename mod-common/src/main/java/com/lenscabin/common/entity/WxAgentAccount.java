package com.lenscabin.common.entity;

import jakarta.persistence.*;
import lombok.Data;
import java.time.LocalDateTime;

/**
 * 微信营销 Agent：店内虚拟机上的微信账号（lc_wx_agent_account）
 */
@Data
@Entity
@Table(name = "lc_wx_agent_account")
public class WxAgentAccount {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "store_id", nullable = false)
    private Long storeId;

    @Column(name = "platform", length = 20)
    private String platform = "WECHAT";

    @Column(name = "name", length = 100)
    private String name;

    @Column(name = "vm_key", length = 100)
    private String vmKey;

    @Column(name = "qr_url", length = 1000)
    private String qrUrl;

    @Column(name = "status", length = 20)
    private String status = "PENDING";

    @Column(name = "remark", length = 500)
    private String remark;

    @Column(name = "contact_total")
    private Integer contactTotal = 0;

    @Column(name = "group_total")
    private Integer groupTotal = 0;

    @Column(name = "auto_reply")
    private Boolean autoReply = false;

    private LocalDateTime bindAt;
    private LocalDateTime unbindAt;
    private LocalDateTime lastActiveAt;
    private LocalDateTime createdAt = LocalDateTime.now();
    private LocalDateTime updatedAt = LocalDateTime.now();

    @PreUpdate
    public void preUpdate() { this.updatedAt = LocalDateTime.now(); }
}
