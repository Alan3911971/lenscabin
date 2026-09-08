package com.lenscabin.common.entity;
import jakarta.persistence.*; import lombok.Data; import java.math.BigDecimal; import java.time.LocalDateTime;
@Data @Entity @Table(name = "lc_withdrawal")
public class Withdrawal {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
    @Column(nullable=false) private Long storeId; private Long applicantId;
    @Column(precision=12,scale=2) private BigDecimal amount;
    @Column(length=20) private String status="PENDING"; // PENDING/APPROVED/REJECTED/PAID
    @Column(length=200) private String bankAccount; @Column(length=200) private String rejectReason;
    private LocalDateTime createdAt=LocalDateTime.now(); private LocalDateTime paidAt;
}