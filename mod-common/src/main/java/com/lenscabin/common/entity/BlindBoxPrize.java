package com.lenscabin.common.entity;

import jakarta.persistence.*;
import lombok.Data;
import java.math.BigDecimal;

@Data
@Entity
@Table(name = "lc_blind_box_prize")
public class BlindBoxPrize {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private Long blindBoxId;

    @Column(nullable = false, length = 30)
    private String prizeType;
    // DISCOUNT / FREE_ORDER / FISSION_TASK / CONSUME_BALANCE / PHYSICAL / COUPON / SERVICE

    @Column(nullable = false, length = 200)
    private String prizeName;

    @Column(precision = 10, scale = 2)
    private BigDecimal prizeValue = BigDecimal.ZERO;  // 奖品面值

    @Column(precision = 5, scale = 2)
    private BigDecimal discountRate;  // 折扣率(0.1=1折, 1.0=原价)

    private int totalQuantity = 0;     // 总数量(0=不限)
    private int usedQuantity = 0;      // 已使用

    @Column(precision = 8, scale = 4)
    private BigDecimal probability;    // 中奖概率(0.01=1%)

    // 分天消费余额专用
    private int dailyAmount = 0;       // 每日发放金额(分)
    private int totalDays = 0;         // 发放天数

    @Column(length = 20)
    private String status = "ACTIVE";  // ACTIVE / DISABLED / EXHAUSTED

    private Long physicalProductId;    // 实物奖品关联商品ID

    private java.time.LocalDateTime createdAt = java.time.LocalDateTime.now();
}
