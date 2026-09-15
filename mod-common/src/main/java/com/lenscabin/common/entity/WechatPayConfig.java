package com.lenscabin.common.entity;

import jakarta.persistence.*;
import lombok.Data;
import java.time.LocalDateTime;

/**
 * 微信支付配置
 * 用于SaaS平台统一管理微信支付商户号配置
 */
@Data
@Entity
@Table(name = "lc_wechat_pay_config")
public class WechatPayConfig {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private String mchId;              // 商户号

    @Column(columnDefinition = "TEXT")
    private String apiCert;            // 商户API证书

    @Column(columnDefinition = "TEXT")
    private String apiPrivateKey;      // 商户API私钥

    @Column(columnDefinition = "TEXT")
    private String apiCertRequest;     // 商户API证书请求

    private String apiV2Key;           // 商户APIv2密钥

    private String apiV3Key;           // 商户解密APIv3密钥

    private String pubKeyId;           // 公钥ID

    @Column(columnDefinition = "TEXT")
    private String wechatPayPublicKey; // 微信支付公钥

    private Boolean enabled = true;    // 是否启用

    private String remark;             // 备注

    private LocalDateTime createdAt = LocalDateTime.now();
    private LocalDateTime updatedAt = LocalDateTime.now();

    @PreUpdate
    public void preUpdate() { this.updatedAt = LocalDateTime.now(); }
}
