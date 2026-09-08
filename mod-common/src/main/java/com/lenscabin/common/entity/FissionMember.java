package com.lenscabin.common.entity;
import jakarta.persistence.*;
import lombok.Data;
import java.math.BigDecimal;
import java.time.LocalDateTime;
/** 知遇会员（297裂变） */
@Data @Entity @Table(name = "lc_fission_member")
public class FissionMember {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
    @Column(nullable=false) private Long userId;
    @Column(nullable=false) private Long storeId;
    @Column(nullable=false) private Long planId;
    private String orderNo;
    private Long promoterId;
    private Integer directCount = 0;
    private Integer teamCount = 0;
    @Column(precision=10,scale=2) private BigDecimal totalEarned = BigDecimal.ZERO;
    @Column(precision=10,scale=2) private BigDecimal balance = BigDecimal.ZERO;
    @Column(columnDefinition="tinyint(1) default 0") private Boolean dividendUnlocked = false;
    private Integer dividendLevel = 1;
    @Column(length=20) private String status = "ACTIVE";
    private LocalDateTime joinedAt = LocalDateTime.now();
}
