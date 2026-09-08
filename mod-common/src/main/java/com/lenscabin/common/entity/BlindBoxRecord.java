package com.lenscabin.common.entity;

import jakarta.persistence.*;
import lombok.Data;
import java.math.BigDecimal;
import java.time.LocalDateTime;

@Data
@Entity
@Table(name = "lc_blind_box_record")
public class BlindBoxRecord {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private Long blindBoxId;

    private Long prizeId;

    @Column(nullable = false)
    private Long memberId;

    @Column(nullable = false)
    private Long storeId;

    private Long orderId;  // 关联订单

    @Column(length = 30)
    private String prizeType;

    @Column(length = 200)
    private String prizeName;

    @Column(precision = 10, scale = 2)
    private BigDecimal prizeValue = BigDecimal.ZERO;

    @Column(precision = 5, scale = 2)
    private BigDecimal discountRate;

    @Column(length = 20)
    private String status = "PENDING";  // PENDING / CLAIMED / EXPIRED / USED

    @Column(precision = 10, scale = 2)
    private BigDecimal consumedAmount = BigDecimal.ZERO;  // 已核销金额

    private LocalDateTime claimedAt;
    private LocalDateTime expiredAt;
    private LocalDateTime createdAt = LocalDateTime.now();
}
