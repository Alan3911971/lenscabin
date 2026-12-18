package com.lenscabin.common.entity;

import jakarta.persistence.*;
import lombok.Data;

/**
 * AI 积分套餐（2026-11-30）
 *
 * <p>价格存「分」，前端展示时 ÷100，避免浮点误差。
 * 积分买断不过期，与 WorkBuddy「套餐积分当月清零」刻意不同：
 * 小店最反感积分月底作废。</p>
 */
@Data
@Entity
@Table(name = "lc_ai_credit_package")
public class AiCreditPackage {
    @Id
    private String packageKey;

    private String name;

    /** 到账积分 */
    private Integer credits;

    /** 售价（分） */
    private Integer priceFen;

    private Boolean enabled = true;

    private Integer sortNo = 0;

    private String note;

    /** 元，用于展示 */
    @Transient
    public String getPriceYuan() {
        int f = priceFen == null ? 0 : priceFen;
        return String.format("%.2f", f / 100.0);
    }
}
