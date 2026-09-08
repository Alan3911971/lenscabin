package com.lenscabin.common.entity;

import jakarta.persistence.*;
import lombok.Data;
import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 门店商品库存（二级库）
 */
@Data
@Entity
@Table(name = "lc_store_product", indexes = {
        @Index(name = "idx_store_product", columnList = "storeId,productId"),
        @Index(name = "idx_store_product_status", columnList = "status")
})
public class StoreProduct {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private Long storeId;       // 门店ID

    @Column(nullable = false)
    private Long merchantProductId;     // 商家商品ID

    @Column(length = 100)
    private String productName; // 商品名称快照

    @Column(length = 50)
    private String productCode; // 商品编码

    private Integer totalStock = 0;      // 总库存
    private Integer availableStock = 0;  // 可用库存
    private Integer lockedStock = 0;     // 锁定库存
    private Integer safetyStock = 10;  // 安全库存

    private BigDecimal costPrice;       // 加权平均成本
    private BigDecimal salePrice;       // 门店零售价

    @Column(length = 20)
    private String status = "ACTIVE";   // ACTIVE / INACTIVE / OUT_OF_STOCK

    @Column(length = 20)
    private String shelfStatus = "ON";  // ON / OFF

    private LocalDateTime lastInboundAt;  // 最后入库时间
    private LocalDateTime lastOutboundAt; // 最后出库时间

    private LocalDateTime createdAt = LocalDateTime.now();
    private LocalDateTime updatedAt = LocalDateTime.now();

    @PreUpdate
    public void preUpdate() { this.updatedAt = LocalDateTime.now(); }
}

