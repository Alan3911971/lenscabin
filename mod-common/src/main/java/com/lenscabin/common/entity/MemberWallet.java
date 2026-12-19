package com.lenscabin.common.entity;

import jakarta.persistence.*;
import lombok.Data;
import java.math.BigDecimal;
import java.time.LocalDateTime;

@Data
@Entity
@Table(name = "lc_member_wallet")
public class MemberWallet {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true)
    private Long memberId;

    @Column(nullable = false)
    private Long storeId;

    @Column(precision = 12, scale = 2)
    private BigDecimal cashBalance = BigDecimal.ZERO;   // 现金充值余额

    @Column(precision = 12, scale = 2)
    private BigDecimal bonusBalance = BigDecimal.ZERO;  // 奖励消费金余额

    @Column(precision = 12, scale = 2)
    private BigDecimal frozenBalance = BigDecimal.ZERO; // 冻结金额

    private LocalDateTime createdAt = LocalDateTime.now();
    private LocalDateTime updatedAt = LocalDateTime.now();

    @PreUpdate
    public void preUpdate() { this.updatedAt = LocalDateTime.now(); }

    @Transient
    public BigDecimal getTotalBalance() {
        return cashBalance.add(bonusBalance).subtract(frozenBalance);
    }
}
