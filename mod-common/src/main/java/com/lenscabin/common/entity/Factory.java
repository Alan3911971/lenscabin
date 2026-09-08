package com.lenscabin.common.entity;

import jakarta.persistence.*;
import lombok.Data;
import java.time.LocalDateTime;

/**
 * SaaS 租户=商家（改造自原Site）
 * 原来Site概念是"站点"，现在是"商家租户"
 */
@Data
@Entity
@Table(name = "lc_factory")
public class Factory {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 100)
    private String factoryName;        // 商家名称（物理列 factory_name）

    @Column(name = "merchant_name", nullable = false, length = 100)
    private String merchantName;       // 冗余同步列（与 factory_name 同步）

    @Column(length = 100)
    private String contactPerson;      // 联系人

    @Column(length = 20)
    private String phone;              // 联系电话

    @Column(length = 100)
    private String domain;             // 域名(保留原site的domain)
    @Column(length = 64, unique = true)
    private String loginAccount;       // 商家后台登录账号

    @Column(length = 255)
    private String loginPwd;           // 加密登录密码

    @Column(length = 128, unique = true)
    private String bindDomain;         // 绑定独立域名

    @Column(nullable = false)
    private Integer domainStatus = 0;  // 0 未绑定 1 已绑定

    @Column(length = 200)
    private String description;

    @Column(length = 200)
    private String logo;

    @Column(length = 20)
    private String level = "B";        // 商家等级: A/B/C

    @Column(length = 20)
    private String status = "ACTIVE";

    private LocalDateTime expiredAt;   // 系统到期时间

    private LocalDateTime createdAt = LocalDateTime.now();
    private LocalDateTime updatedAt = LocalDateTime.now();

    @PreUpdate
    public void preUpdate() { this.updatedAt = LocalDateTime.now(); }
}