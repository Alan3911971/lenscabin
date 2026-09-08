package com.lenscabin.common.entity;

import jakarta.persistence.*;
import lombok.Data;
import java.math.BigDecimal;
import java.time.LocalDateTime;

@Data
@Entity
@Table(name = "lc_site_balance")
public class SiteBalance {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true)
    private Long siteId;

    @Column(nullable = false, precision = 12, scale = 2)
    private BigDecimal balance = BigDecimal.ZERO; // 余额

    @Column(precision = 12, scale = 2)
    private BigDecimal totalRecharged = BigDecimal.ZERO; // 累计充值

    @Column(precision = 12, scale = 2)
    private BigDecimal totalConsumed = BigDecimal.ZERO;  // 累计消耗

    private LocalDateTime updatedAt = LocalDateTime.now();

    @PreUpdate
    public void preUpdate() { this.updatedAt = LocalDateTime.now(); }
}
