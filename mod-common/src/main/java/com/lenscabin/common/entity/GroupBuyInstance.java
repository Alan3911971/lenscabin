package com.lenscabin.common.entity;
import jakarta.persistence.*;
import lombok.Data;
import java.math.BigDecimal;
import java.time.LocalDateTime;

@Data @Entity @Table(name = "lc_group_buy_instance")
public class GroupBuyInstance {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
    @Column(nullable=false) private Long groupBuyId;
    @Column(nullable=false) private Long storeId;
    @Column(length=50) private String groupNo;
    @Column(length=20) private String status="PENDING"; // PENDING/FULL/FAILED/COMPLETED
    private int currentCount=0;
    private int targetCount=2;
    @Column(length=20) private String groupType = "NORMAL"; // NORMAL / LADDER
    @Column(precision=10,scale=2) private BigDecimal currentPrice;
    @Column(columnDefinition="TEXT") private String members;
    private LocalDateTime expireAt;
    private LocalDateTime createdAt=LocalDateTime.now();
    private LocalDateTime completedAt;
}
