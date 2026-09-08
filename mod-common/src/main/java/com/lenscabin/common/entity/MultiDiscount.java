package com.lenscabin.common.entity;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.LocalDateTime;

/** 多副折扣 */
@Entity
@Table(name = "lc_multi_discount")
public class MultiDiscount {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
    @Column(nullable = false) private Long storeId;
    @Column(nullable = false) private int count = 2;       // 购买数量
    @Column(length = 20) private String unit = "副";
    @Column(precision = 5, scale = 2) private BigDecimal discountPercent = new BigDecimal("0.90");
    @Column(length = 20) private String status = "ACTIVE";
    private LocalDateTime createdAt = LocalDateTime.now();
    public Long getId() { return id; } public void setId(Long id) { this.id = id; }
    public Long getStoreId() { return storeId; } public void setStoreId(Long storeId) { this.storeId = storeId; }
    public int getCount() { return count; } public void setCount(int count) { this.count = count; }
    public String getUnit() { return unit; } public void setUnit(String unit) { this.unit = unit; }
    public BigDecimal getDiscountPercent() { return discountPercent; } public void setDiscountPercent(BigDecimal discountPercent) { this.discountPercent = discountPercent; }
    public String getStatus() { return status; } public void setStatus(String status) { this.status = status; }
    public LocalDateTime getCreatedAt() { return createdAt; } public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
}
