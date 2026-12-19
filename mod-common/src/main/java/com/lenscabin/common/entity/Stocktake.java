package com.lenscabin.common.entity;
import jakarta.persistence.*; import lombok.Data; import java.time.LocalDateTime;
@Data @Entity @Table(name = "lc_stocktake")
public class Stocktake {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
    @Column(nullable=false) private Long storeId;
    @Column(length=50) private String stocktakeNo;
    @Column(length=20) private String stocktakeType; // FULL / RANDOM
    @Column(length=20) private String status="DRAFT"; // DRAFT/IN_PROGRESS/COMPLETED
    @Column(columnDefinition="TEXT") private String items; // JSON: {productId,systemQty,actualQty,diff}
    @Column(columnDefinition="TEXT") private String notes;
    private Long staffId; private String staffName;
    private LocalDateTime createdAt=LocalDateTime.now(); private LocalDateTime completedAt;
}