package com.lenscabin.common.entity;

import jakarta.persistence.*;
import lombok.Data;
import java.time.LocalDateTime;

/**
 * 额度消耗流水
 * 记录每次AI试戴/Agent调用的扣费明细
 */
@Data
@Entity
@Table(name = "lc_quota_consumption", indexes = {
    @Index(name = "idx_qc_store", columnList = "storeId"),
    @Index(name = "idx_qc_factory", columnList = "factoryId"),
    @Index(name = "idx_qc_created", columnList = "createdAt")
})
public class QuotaConsumption {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private Long storeId;            // 门店ID

    private Long factoryId;          // 商家ID（冗余查询）

    @Column(nullable = false, length = 20)
    private String quotaType;        // TRYON / MODEL

    @Column(length = 50)
    private String agentType;        // null(试戴) / MAVIS / PRODUCT / CONTENT / VIDEO / FRONTEND / MARKETING / DATA / AFTERSALE

    private int tryonCount = 1;      // 消耗的火山次数（type=TRYON时，默认1次）

    private Long modelTokens = 0L;   // 消耗的token数（type=MODEL时）

    @Column(length = 500)
    private String remark;           // 备注（如：AI试戴/商品上架/视频创作）

    @Column(length = 50)
    private String source;           // 来源：STORE_TRYON / ONLINE_TRYON / AGENT

    private Long refId;              // 关联业务ID（如试戴记录ID/Agent任务ID）

    private LocalDateTime createdAt = LocalDateTime.now();
}