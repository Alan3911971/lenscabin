package com.lenscabin.common.entity;

import jakarta.persistence.*;
import lombok.Data;
import java.math.BigDecimal;
import java.time.LocalDateTime;

@Data
@Entity
@Table(name = "lc_wallet_transaction")
public class WalletTransaction {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private Long walletId;

    @Column(nullable = false, length = 30)
    private String txType;
    // RECHARGE / CONSUME / BONUS_GRANT / BONUS_EXPIRE / REFUND / FREEZE / UNFREEZE

    @Column(nullable = false, precision = 12, scale = 2)
    private BigDecimal amount;

    @Column(precision = 12, scale = 2)
    private BigDecimal balanceAfter;

    @Column(length = 20)
    private String accountType;  // CASH / BONUS

    private Long sourceOrderId;

    @Column(columnDefinition = "TEXT")
    private String remark;

    private LocalDateTime createdAt = LocalDateTime.now();
}
