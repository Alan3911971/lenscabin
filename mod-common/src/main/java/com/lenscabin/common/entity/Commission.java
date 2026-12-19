package com.lenscabin.common.entity;
import jakarta.persistence.*; import lombok.Data; import java.math.BigDecimal; import java.time.LocalDateTime;
@Data @Entity @Table(name = "lc_commission")
public class Commission {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
    @Column(nullable=false) private Long storeId; @Column(nullable=false) private Long guideId;
    private Long orderId; @Column(precision=10,scale=2) private BigDecimal orderAmount;
    @Column(precision=10,scale=2) private BigDecimal commissionRate; @Column(precision=10,scale=2) private BigDecimal commissionAmount;
    @Column(length=20) private String status="PENDING"; // PENDING/SETTLED/PAID
    private String period; private LocalDateTime createdAt=LocalDateTime.now();
}