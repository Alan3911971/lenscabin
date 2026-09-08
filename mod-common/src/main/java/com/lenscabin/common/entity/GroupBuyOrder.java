package com.lenscabin.common.entity;
import jakarta.persistence.*;
import lombok.Data;
import java.math.BigDecimal;
import java.time.LocalDateTime;
@Data @Entity @Table(name = "lc_group_buy_order")
public class GroupBuyOrder {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
    @Column(nullable=false) private Long groupBuyId;
    @Column(nullable=false) private Long orderId;
    @Column(nullable=false) private Long memberId;
    @Column(nullable=false) private Long storeId;
    @Column(length=50) private String groupId;
    private boolean leader=false;
    @Column(length=20) private String status="PENDING"; // PENDING/FULL/EXPIRED
    private LocalDateTime createdAt=LocalDateTime.now();
}