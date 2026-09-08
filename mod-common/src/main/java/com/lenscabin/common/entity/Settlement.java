package com.lenscabin.common.entity;
import jakarta.persistence.*; import lombok.Data; import java.math.BigDecimal; import java.time.LocalDateTime;
@Data @Entity @Table(name = "lc_settlement")
public class Settlement {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
    @Column(nullable=false) private Long storeId; private Long factoryId;
    @Column(length=50) private String settlementNo; @Column(length=20) private String settlementType; // STORE / FACTORY / PLATFORM
    @Column(precision=12,scale=2) private BigDecimal totalAmount; @Column(precision=12,scale=2) private BigDecimal paidAmount;
    @Column(length=20) private String status="PENDING"; private String period; // 2026-07
    private LocalDateTime createdAt=LocalDateTime.now(); private LocalDateTime paidAt;
}