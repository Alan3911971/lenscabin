package com.lenscabin.common.entity;

import jakarta.persistence.*;
import lombok.Data;
import java.time.LocalDateTime;

/**
 * 微信营销 Agent：账号通讯录联系人（lc_wx_contact）
 */
@Data
@Entity
@Table(name = "lc_wx_contact")
public class WxContact {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "store_id", nullable = false)
    private Long storeId;

    @Column(name = "account_id", nullable = false)
    private Long accountId;

    @Column(name = "contact_name", length = 200)
    private String contactName;

    @Column(name = "group_name", length = 100)
    private String groupName;

    @Column(name = "phone", length = 30)
    private String phone;

    private LocalDateTime createdAt = LocalDateTime.now();
    private LocalDateTime updatedAt = LocalDateTime.now();

    @PreUpdate
    public void preUpdate() { this.updatedAt = LocalDateTime.now(); }
}
