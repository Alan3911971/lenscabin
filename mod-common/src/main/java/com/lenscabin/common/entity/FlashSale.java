package com.lenscabin.common.entity;
import jakarta.persistence.*;
import lombok.Data;
import java.math.BigDecimal;
import java.time.LocalDateTime;

@Data @Entity @Table(name = "lc_flash_sale")
public class FlashSale {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
    @Column(nullable=false) private Long storeId;
    private Long productId; // 营销中心按商品名录入，productId 可空
    @Column(length=200) private String productName;
    @Column(length=50) private String activityNo;
    @Column(precision=10,scale=2) private BigDecimal originalPrice;
    @Column(nullable=false,precision=10,scale=2) private BigDecimal seckillPrice;
    @Column(length=20) private String seckillType = "GOODS"; // GOODS / SERVICE / LENS
    @Column(length=20) private String channel = "ALL"; // STORE / ONLINE / CHANNEL / ALL
    private int totalStock=0; private int lockedStock=0; private int soldStock=0;
    private int limitPerPerson=1;
    private Integer customDegreeDeadlineHours = 24; // 验光处置单上传截止小时数
    @Column(length=1) private String supportCustomDegree = "N"; // Y / N
    @Column(length=1) private String storeRedeemOnly = "N"; // Y / N 仅到店核销
    private LocalDateTime startTime; private LocalDateTime endTime;
    @Column(length=20) private String status="DRAFT"; // DRAFT/ACTIVE/ENDED/CANCELLED
    @Column(columnDefinition="TEXT") private String remark;
    private LocalDateTime createdAt=LocalDateTime.now(); private LocalDateTime updatedAt=LocalDateTime.now();
    @PreUpdate public void preUpdate(){this.updatedAt=LocalDateTime.now();}
}
