package com.lenscabin.common.entity;
import jakarta.persistence.*;
import lombok.Data;
import java.math.BigDecimal;
import java.time.LocalDateTime;

@Data @Entity @Table(name = "lc_coupon")
public class Coupon {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
    @Column(nullable=false) private Long storeId;
    @Column(nullable=false, length=200) private String title;
    @Column(length=50) private String couponNo;
    @Column(length=20) private String couponType; // FULL_REDUCTION / DISCOUNT / NO_THRESHOLD / FREE_SERVICE / CATEGORY
    @Column(precision=10,scale=2) private BigDecimal discountAmount;
    @Column(precision=10,scale=2) private BigDecimal thresholdAmount;
    @Column(precision=5,scale=2) private BigDecimal discountRate;
    @Column(length=20) private String channel = "ALL"; // STORE / ONLINE / CHANNEL / ALL
    @Column(length=20) private String applicableScope = "ALL"; // ALL / CATEGORY / PRODUCT
    @Column(length=500) private String applicableProducts;
    @Column(length=100) private String applicableCategory;
    private int totalQuantity=0; private int issuedQuantity=0; private int usedQuantity=0;
    private int limitPerPerson=1;
    private LocalDateTime startTime; private LocalDateTime endTime;
    @Column(length=20) private String status="DRAFT"; // DRAFT/ACTIVE/ENDED/CANCELLED
    @Column(length=20) private String stackRule = "EXCLUSIVE"; // STACK / EXCLUSIVE
    @Column(length=20) private String refundRule = "NO_RETURN"; // RETURN / NO_RETURN
    @Column(columnDefinition="TEXT") private String remark;
    private LocalDateTime createdAt=LocalDateTime.now(); private LocalDateTime updatedAt=LocalDateTime.now();
    @PreUpdate public void preUpdate(){this.updatedAt=LocalDateTime.now();}
}
