package com.lenscabin.common.entity;

import jakarta.persistence.*;
import lombok.Data;
import java.time.LocalDateTime;

/**
 * 门店统一库存（镜架 + 镜片）
 * PH1-12: skuType=FRAME 对应 lc_frame, skuType=LENS 对应 lc_lens_product
 */
@Data
@Entity
@Table(name = "lc_store_inventory",
       uniqueConstraints = @UniqueConstraint(columnNames = {"storeId", "skuType", "skuId"}))
public class StoreInventory {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private Long storeId;

    /** FRAME / LENS */
    @Column(nullable = false, length = 10)
    private String skuType;

    /** frameId 或 lensId */
    @Column(nullable = false)
    private Long skuId;

    @Column(length = 200)
    private String skuName;

    private Integer quantity = 0;

    /** 库位 */
    @Column(length = 50)
    private String location;

    private LocalDateTime createdAt = LocalDateTime.now();
    private LocalDateTime updatedAt = LocalDateTime.now();

    @PreUpdate
    public void preUpdate() { this.updatedAt = LocalDateTime.now(); }
}
