package com.lenscabin.common.entity;
import jakarta.persistence.*;
import lombok.Data;
import java.math.BigDecimal;
import java.time.LocalDateTime;

@Data @Entity @Table(name = "lc_group_buy")
public class GroupBuy {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
    @Column(nullable=false) private Long storeId;
    private Long productId; // 营销中心按商品名录入，productId 可空
    @Column(length=200) private String productName;
    @Column(length=50) private String activityNo;
    @Column(precision=10,scale=2) private BigDecimal originalPrice;
    @Column(precision=10,scale=2) private BigDecimal groupPrice;
    @Column(length=20) private String groupType = "NORMAL"; // NORMAL / LADDER
    @Column(length=20) private String channel = "ALL"; // STORE / ONLINE / CHANNEL / ALL
    @Column(length=20) private String activityType = "GOODS"; // GOODS / SERVICE
    @Column(length=1) private String supportCustomLens = "N"; // Y / N
    private int groupSize=2; private int maxGroups=0; private int formedGroups=0;
    private int orderCount=0; private BigDecimal saleAmount=BigDecimal.ZERO;
    @Column(columnDefinition="TEXT") private String ladderConfig; // JSON for ladder
    private LocalDateTime startTime; private LocalDateTime endTime;
    @Column(length=20) private String status="DRAFT"; // DRAFT/ACTIVE/ENDED/CANCELLED
    @Column(columnDefinition="TEXT") private String remark;
    private LocalDateTime createdAt=LocalDateTime.now(); private LocalDateTime updatedAt=LocalDateTime.now();
    @PreUpdate public void preUpdate(){this.updatedAt=LocalDateTime.now();}
}
