package com.lenscabin.common.entity;
import jakarta.persistence.*;
import lombok.Data;
import java.math.BigDecimal;
import java.time.LocalDateTime;
@Data @Entity @Table(name = "lc_fission_plan")
public class FissionPlan {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
    @Column(nullable=false) private Long storeId;
    @Column(nullable=false, length=200) private String title;
    @Column(length=50) private String memberName = "知遇会员";
    @Column(precision=10,scale=2) private BigDecimal price = new BigDecimal("297.00");
    private Long productId;
    @Column(length=20) private String rewardType = "PERCENTAGE";
    @Column(precision=10,scale=2) private BigDecimal rewardValue = BigDecimal.ZERO;
    @Column(precision=5,scale=2) private BigDecimal level1Rate = new BigDecimal("20.00");
    @Column(precision=5,scale=2) private BigDecimal level2Rate = new BigDecimal("80.00");
    @Column(precision=5,scale=2) private BigDecimal level3Rate = BigDecimal.ZERO;
    private Integer teamSize = 7;
    @Column(precision=10,scale=2) private BigDecimal teamBonus = new BigDecimal("180.00");
    private Integer maxLevels = 2;
    private Integer dividendThresholdTeams = 3;
    private Integer dividendThresholdInvites = 9;
    @Column(precision=5,scale=2) private BigDecimal dividendRate = new BigDecimal("2.00");
    @Column(precision=10,scale=2) private BigDecimal withdrawMin = new BigDecimal("100.00");
    @Column(length=20) private String status = "ACTIVE";
    private LocalDateTime createdAt = LocalDateTime.now();
}
