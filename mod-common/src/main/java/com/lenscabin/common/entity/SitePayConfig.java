package com.lenscabin.common.entity;

import jakarta.persistence.*;
import lombok.Data;
import java.time.LocalDateTime;

/**
 * 商户支付配置 - 每个站点的微信/支付宝配置
 */
@Data
@Entity
@Table(name = "lc_site_pay_config")
public class SitePayConfig {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** 关联站点 */
    @Column(nullable = false, unique = true)
    private Long siteId;

    // ===== 微信支付 =====
    @Column(length = 32)
    private String wxMchid;           // 微信商户号

    @Column(length = 64)
    private String wxSerialNo;         // 证书序列号

    @Column(length = 255)
    private String wxCertPath;         // 微信支付商户证书路径(PEM)

    @Column(length = 255)
    private String wxCertKeyPath;      // 微信支付商户证书私钥路径(PEM)

    @Column(columnDefinition = "TEXT")
    private String wxPrivateKey;       // 商户私钥(PEM)

    @Column(length = 64)
    private String wxApiV3Key;         // APIv3密钥(32位)

    @Column(length = 32)
    private String wxAppId;            // 微信AppID(公众号/小程序)

    // ===== 支付宝 =====
    @Column(length = 32)
    private String aliAppId;           // 支付宝APPID

    @Column(columnDefinition = "TEXT")
    private String aliPrivateKey;      // 应用私钥

    @Column(columnDefinition = "TEXT")
    private String aliPublicKey;       // 支付宝公钥

    @Column(length = 20)
    private String status = "ACTIVE";  // ACTIVE / DISABLED

    private LocalDateTime createdAt = LocalDateTime.now();
    private LocalDateTime updatedAt = LocalDateTime.now();

    @PreUpdate
    public void preUpdate() { this.updatedAt = LocalDateTime.now(); }
}
