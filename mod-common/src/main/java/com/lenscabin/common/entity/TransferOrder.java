package com.lenscabin.common.entity;
import jakarta.persistence.*; import lombok.Data; import java.time.LocalDateTime;
@Data @Entity @Table(name = "lc_transfer_order")
public class TransferOrder {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
    @Column(nullable=false) private Long fromStoreId;
    @Column(nullable=false) private Long toStoreId;
    @Column(length=50) private String orderNo;
    @Column(length=20) private String transferType; // IN / OUT
    @Column(length=20) private String status="PENDING"; // PENDING/IN_TRANSIT/RECEIVED/CANCELLED
    @Column(columnDefinition="TEXT") private String items; // JSON
    private LocalDateTime createdAt=LocalDateTime.now();
}