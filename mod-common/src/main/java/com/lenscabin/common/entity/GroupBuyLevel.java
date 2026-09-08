package com.lenscabin.common.entity;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.LocalDateTime;

/** 阶梯拼团档位 */
@Entity
@Table(name = "lc_group_buy_level")
public class GroupBuyLevel {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
    @Column(nullable = false) private Long storeId;
    private Long groupBuyId;
    @Column(nullable = false) private int levelNo = 1;
    @Column(nullable = false) private int minPeople = 2;
    @Column(precision = 5, scale = 2) private BigDecimal discountPercent = new BigDecimal("0.90");
    @Column(length = 20) private String status = "ACTIVE";
    private LocalDateTime createdAt = LocalDateTime.now();
    public Long getId() { return id; } public void setId(Long id) { this.id = id; }
    public Long getStoreId() { return storeId; } public void setStoreId(Long storeId) { this.storeId = storeId; }
    public Long getGroupBuyId() { return groupBuyId; } public void setGroupBuyId(Long groupBuyId) { this.groupBuyId = groupBuyId; }
    public int getLevelNo() { return levelNo; } public void setLevelNo(int levelNo) { this.levelNo = levelNo; }
    public int getMinPeople() { return minPeople; } public void setMinPeople(int minPeople) { this.minPeople = minPeople; }
    public BigDecimal getDiscountPercent() { return discountPercent; } public void setDiscountPercent(BigDecimal discountPercent) { this.discountPercent = discountPercent; }
    public String getStatus() { return status; } public void setStatus(String status) { this.status = status; }
    public LocalDateTime getCreatedAt() { return createdAt; } public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
}
