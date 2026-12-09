package com.lenscabin.common.entity;

import jakarta.persistence.*;
import lombok.Data;
import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 消费者个人资料（跨门店/跨渠道统一）
 */
@Data
@Entity
@Table(name = "lc_customer_profile")
public class CustomerProfile {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    private Long storeId;             // 所属门店（首次捕获的工厂店）

    @Column(unique = true, length = 100)
    private String unionId;           // 微信unionId（跨公众号/小程序统一）

    @Column(length = 100)
    private String openid;            // 当前公众号openid

    @Column(length = 100)
    private String miniOpenid;        // 小程序openid

    @Column(length = 100)
    private String nickname;

    @Column(length = 500)
    private String avatar;

    @Column(length = 20)
    private String phone;

    @Column(length = 100)
    private String password;          // 密码（BCrypt加密）

    @Column(length = 50)
    private String realName;

    @Column(length = 10)
    private String gender;

    @Column(length = 50)
    private String birthday;

    @Column(length = 20)
    private String memberLevel = "NORMAL";  // NORMAL / SILVER / GOLD / DIAMOND

    private int points = 0;

    @Column(length = 200)
    private String tags;              // 行为标签

    // 人脸特征
    @Column(columnDefinition = "TEXT")
    private String faceData;          // 人脸特征JSON

    // 试戴画像
    @Column(length = 200)
    private String tryonPreference;   // 偏好JSON: 材质/形状/颜色

    private int totalTryonCount = 0;
    private int totalOrders = 0;

    @Column(columnDefinition = "DECIMAL(12,2) default 0")
    private BigDecimal totalSpent = BigDecimal.ZERO;

    private LocalDateTime lastTryonAt;
    private LocalDateTime lastOrderAt;
    private LocalDateTime lastVisitAt;
    private LocalDateTime createdAt = LocalDateTime.now();
    private LocalDateTime updatedAt = LocalDateTime.now();

    @PreUpdate
    public void preUpdate() { this.updatedAt = LocalDateTime.now(); }
}