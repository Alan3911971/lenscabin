package com.lenscabin.common.entity;

import jakarta.persistence.*;
import lombok.Data;
import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 门店线上商城配置
 */
@Data
@Entity
@Table(name = "lc_store_online_shop")
public class StoreOnlineShop {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true)
    private Long storeId;

    @Column(length = 100)
    private String shopName;

    @Column(length = 500)
    private String shopLogo;

    @Column(length = 2000)
    private String bannerImages;      // JSON数组

    @Column(columnDefinition = "TEXT")
    private String productIds;        // JSON: 上架镜架ID列表

    @Column(length = 50)
    private String deliveryType = "EXPRESS"; // EXPRESS / PICKUP / BOTH

    @Column(precision = 10, scale = 2)
    private BigDecimal freeShippingThreshold; // 包邮门槛

    @Column(length = 20)
    private String status = "OPEN";   // OPEN / CLOSED / MAINTENANCE

    @Column(columnDefinition = "TEXT")
    private String customCss;         // 自定义CSS

    private LocalDateTime createdAt = LocalDateTime.now();
    private LocalDateTime updatedAt = LocalDateTime.now();

    @PreUpdate
    public void preUpdate() { this.updatedAt = LocalDateTime.now(); }
}