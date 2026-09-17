package com.lenscabin.common.entity;

import jakarta.persistence.*;
import lombok.Data;
import java.time.LocalDateTime;

/**
 * 火山引擎账号配置
 * 支持多账号配置和切换
 */
@Data
@Entity
@Table(name = "lc_volc_account")
public class VolcAccount {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /**
     * 账号手机号
     */
    @Column(length = 20)
    private String accountPhone;

    /**
     * 账号名称（用于标识和切换）
     */
    @Column(length = 100, nullable = false)
    private String accountName;

    /**
     * 账号类型：ARK（方舟Bearer Token）或 CV（视觉AK/SK）
     */
    @Column(length = 20, nullable = false)
    private String accountType = "ARK";

    /**
     * Access Key（CV模式 / ARK模式管控面API认证）
     */
    @Column(length = 200)
    private String accessKey;

    /**
     * Secret Key（CV模式 / ARK模式管控面API认证）
     */
    @Column(length = 200)
    private String secretKey;

    /**
     * 区域（CV模式，默认cn-north-1）
     */
    @Column(length = 50)
    private String region = "cn-north-1";

    /**
     * Ark API Key（ARK模式）
     */
    @Column(length = 200)
    private String arkApiKey;

    /**
     * Ark 模型名称（ARK模式）
     */
    @Column(length = 200)
    private String arkModel = "doubao-seedream-3-0-t2i-250415";

    /**
     * 视觉模型（用于脸型分析）
     */
    @Column(length = 200)
    private String visionModel;

    /**
     * 是否为当前激活账号
     */
    @Column(nullable = false)
    private Boolean active = false;

    /**
     * 账号状态：ACTIVE（可用）、DISABLED（禁用）
     */
    @Column(length = 20, nullable = false)
    private String status = "ACTIVE";

    /**
     * 备注说明
     */
    @Column(length = 500)
    private String remark;

    /**
     * 最后使用时间
     */
    private LocalDateTime lastUsedAt;

    /**
     * 账号余额（图中图剩余次数，如"443次"）
     */
    @Column(length = 20)
    private String balance;

    /**
     * 余额最后更新时间
     */
    private LocalDateTime balanceUpdatedAt;

    /**
     * 资金账户余额（元，火山引擎可用余额，如"77.01"）
     */
    @Column(length = 20)
    private String cashBalance;

    /**
     * 资金余额最后更新时间
     */
    private LocalDateTime cashBalanceUpdatedAt;

    /**
     * 创建时间
     */
    @Column(nullable = false, updatable = false)
    private LocalDateTime createdAt = LocalDateTime.now();

    /**
     * 更新时间
     */
    private LocalDateTime updatedAt = LocalDateTime.now();

    @PreUpdate
    public void preUpdate() {
        this.updatedAt = LocalDateTime.now();
    }
}
