package com.lenscabin.common.entity;
import jakarta.persistence.*;
import lombok.Data;
import java.math.BigDecimal;
import java.time.LocalDateTime;
@Data @Entity @Table(name = "lc_fission_reward")
public class FissionReward {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
    @Column(nullable=false) private Long planId;
    @Column(nullable=false) private Long promoterId;
    private Long orderId;
    @Column(precision=10,scale=2) private BigDecimal rewardAmount;
    private int level=1;
    @Column(length=20) private String status="PENDING"; // PENDING/SETTLED/PAID
    private LocalDateTime createdAt=LocalDateTime.now();
}