package com.lenscabin.common.entity;

import jakarta.persistence.*;
import lombok.Data;
import java.time.LocalDateTime;

@Data
@Entity
@Table(name = "lc_address")
public class Address {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private Long siteId;

    @Column(nullable = false)
    private Long userId;

    @Column(nullable = false, length = 100)
    private String consignee;      // 收货人

    @Column(nullable = false, length = 20)
    private String phone;          // 联系电话

    @Column(nullable = false, length = 500)
    private String address;        // 详细地址

    @Column(length = 100)
    private String region;         // 地区

    @Column(nullable = false)
    private Boolean isDefault = false;  // 是否默认

    @Column(length = 20)
    private String status = "ACTIVE";

    private LocalDateTime createdAt = LocalDateTime.now();
    private LocalDateTime updatedAt = LocalDateTime.now();

    @PreUpdate
    public void preUpdate() { this.updatedAt = LocalDateTime.now(); }
}