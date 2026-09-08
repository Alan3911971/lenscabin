package com.lenscabin.common.entity;

import jakarta.persistence.*;
import lombok.Data;
import java.time.LocalDateTime;

@Data
@Entity
@Table(name = "lc_site")
public class Site {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true, length = 100)
    private String domain;         // 子站点域名, e.g. lenscabin.com

    @Column(nullable = false, length = 100)
    private String siteName;       // 站点名称

    @Column(length = 500)
    private String description;    // 站点描述

    @Column(length = 255)
    private String logo;           // Logo URL

    @Column(length = 50)
    private String template;

    @Column(nullable = false)
    private Long storeId = 0L;       // 关联门店ID（0 = 未关联门店的独立站点）

    private Long factoryId;          // 关联商家ID       // 前端模板标识

    @Column(nullable = false, length = 20)
    private String status = "ACTIVE"; // ACTIVE, DISABLED

    private LocalDateTime createdAt = LocalDateTime.now();
    private LocalDateTime updatedAt = LocalDateTime.now();

    @PreUpdate
    public void preUpdate() { this.updatedAt = LocalDateTime.now(); }
}
