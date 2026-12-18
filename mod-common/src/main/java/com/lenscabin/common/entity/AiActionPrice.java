package com.lenscabin.common.entity;

import jakarta.persistence.*;
import lombok.Data;

/**
 * AI 动作积分定价（2026-11-30）
 *
 * <p>口径参照 WorkBuddy：按「动作」定价，一个动作一个固定分值，
 * 店主能预期一次操作花多少分；token 只作为成本参考（token_cap）记在流水里。</p>
 */
@Data
@Entity
@Table(name = "lc_ai_action_price")
public class AiActionPrice {
    /** 动作键，如 PRODUCT_INTAKE / AGENT_CHAT */
    @Id
    @Column(length = 50)
    private String actionKey;

    @Column(nullable = false, length = 100)
    private String actionName;

    /** 每次消耗积分 */
    @Column(nullable = false)
    private Integer credits = 1;

    /** 参考 token 上限，仅用于成本预警 */
    private Long tokenCap = 0L;

    private Integer enabled = 1;

    @Column(length = 200)
    private String note;
}
