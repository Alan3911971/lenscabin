package com.lenscabin.common.entity;

import jakarta.persistence.*;
import lombok.Data;
import java.time.LocalDateTime;

/**
 * SaaS 商家（原商家租户概念，改造自原Site）
 */
@Data
@Entity
@Table(name = "lc_factory_disabled")
public class Merchant {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "merchant_name", nullable = false, length = 100)
    private String merchantName;        // 商家名称（仅元数据占位，不映射 lc_factory）

    @Column(length = 100)
    private String contactPerson;      // 联系人

    @Column(length = 20)
    private String phone;              // 联系电话

    @Column(length = 100)
    private String domain;             // 域名(保留原site的domain)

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