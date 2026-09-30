package com.lenscabin.common.entity;

import jakarta.persistence.*;
import lombok.Data;
import java.time.LocalDateTime;

/**
 * 门店公众号/小程序配置
 */
@Data
@Entity
@Table(name = "lc_store_wechat_config")
public class StoreWechatConfig {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true)
    private Long storeId;

    // 公众号配置
    @Column(length = 100)
    private String mpAppId;
    @Column(length = 200)
    private String mpAppSecret;
    @Column(length = 100)
    private String mpName;
    @Column(length = 500)
    private String mpQrcode;
    @Column(length = 2000)
    private String mpMenuConfig;     // JSON: 自定义菜单

    // 小程序配置
    @Column(length = 100)
    private String miniAppId;
    @Column(length = 200)
    private String miniAppSecret;
    @Column(length = 100)
    private String miniAppName;
    @Column(length = 500)
    private String miniAppQrcode;
    @Column(length = 1000)
    private String miniAppServerDomain; // JSON: 服务器域名

    // 模板消息配置
    @Column(columnDefinition = "TEXT")
    private String templateMsgConfig;  // JSON: 各场景模板ID

    // 自动回复
    @Column(columnDefinition = "TEXT")
    private String autoReplyConfig;    // JSON: 关注/关键词/默认回复

    // 微信支付配置
    @Column(length = 100)
    private String payMchId;           // 微信支付商户号
    @Column(length = 200)
    private String payApiKey;          // 微信支付 API 密钥(V2)
    @Column(length = 200)
    private String payApiV3Key;        // 微信支付 API V3 密钥
    @Column(length = 500)
    private String payNotifyUrl;       // 支付回调地址
    @Column(length = 200)
    private String payCertSerialNo;    // 商户证书序列号(可选)

    // 支付宝配置
    @Column(length = 100)
    private String alipayAppId;         // 支付宝应用APPID
    @Column(columnDefinition = "TEXT")
    private String alipayPrivateKey;    // 支付宝应用私钥
    @Column(columnDefinition = "TEXT")
    private String alipayPublicKey;     // 支付宝公钥
    @Column(length = 500)
    private String alipayNotifyUrl;     // 支付宝回调地址

    // 抖音小程序配置（试镜舱）
    @Column(length = 100)
    private String douyinAppId;         // 抖音小程序 AppID
    @Column(length = 200)
    private String douyinAppSecret;     // 抖音小程序 AppSecret
    @Column(length = 100)
    private String douyinAppName;       // 抖音小程序名称
    @Column(length = 500)
    private String douyinAppQrcode;     // 抖音体验版二维码
    @Column(length = 1000)
    private String douyinServerDomain;  // JSON: 抖音服务器域名

    @Column(length = 20)
    private String status = "ACTIVE";

    private LocalDateTime createdAt = LocalDateTime.now();
    private LocalDateTime updatedAt = LocalDateTime.now();

    @PreUpdate
    public void preUpdate() { this.updatedAt = LocalDateTime.now(); }
}