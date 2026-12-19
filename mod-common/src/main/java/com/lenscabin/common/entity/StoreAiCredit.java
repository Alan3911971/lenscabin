package com.lenscabin.common.entity;

import jakarta.persistence.*;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 门店 AI 积分账户（2026-11-30 上线）
 *
 * <p>与 {@link StoreQuotaModel}（token 额度，历史体系）并存但互不影响：
 * 店主侧只看这张表的「积分」，token 只进 {@link AiCreditLog#getTokens()} 做成本核算。</p>
 *
 * <p>扣减必须走 {@code deductCreditsAtomic} 原子 UPDATE，禁止「先查后 save」，
 * 并发下会透支。</p>
 */
@Data
@Entity
@Table(name = "lc_store_ai_credit")
public class StoreAiCredit {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true)
    private Long storeId;

    /** 当前积分余额 */
    private Integer balance = 0;

    /** 累计充值（含赠送）积分 */
    private Integer totalRecharged = 0;

    /** 累计消耗积分 */
    private Integer totalConsumed = 0;

    private LocalDateTime updatedAt = LocalDateTime.now();

    @PreUpdate
    public void preUpdate() { this.updatedAt = LocalDateTime.now(); }
}
