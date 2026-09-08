package com.lenscabin.common.entity;
import jakarta.persistence.*;
import lombok.Data;
import java.math.BigDecimal;
import java.time.LocalDateTime;
@Data @Entity @Table(name = "lc_coupon_record")
public class CouponRecord {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
    @Column(nullable=false) private Long couponId;
    @Column(nullable=false) private Long memberId;
    @Column(nullable=false) private Long storeId;
    private Long orderId;
    @Column(length=20) private String status="AVAILABLE"; // AVAILABLE/USED/EXPIRED
    @Column(precision=10,scale=2) private BigDecimal usedAmount;
    private LocalDateTime usedAt; private LocalDateTime claimedAt=LocalDateTime.now();
}