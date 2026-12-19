package com.lenscabin.common.entity;

import jakarta.persistence.*;
import lombok.Data;
import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 商家(工厂)物料
 *
 * 分类: RAW_FRAME(镜框原料), LENS_BLANK(镜片毛坯),
 *       HARDWARE(五金辅料), SEMI_FINISHED(半成品),
 *       FINISHED(成品), DEFECTIVE(不良品)
 */
@Data
@Entity
@Table(name = "lc_merchant_material", indexes = {
    @Index(name = "idx_mat_code", columnList = "materialCode"),
    @Index(name = "idx_mat_category", columnList = "factoryId,category")
})
public class MerchantMaterial {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private Long factoryId;

    /** 物料编码 */
    @Column(nullable = false, length = 50)
    private String materialCode;

    /** 物料名称 */
    @Column(nullable = false, length = 200)
    private String materialName;

    /** 规格型号 */
    @Column(length = 200)
    private String spec;

    /** 单位: 副/片/个/盒/卷 */
    @Column(length = 10)
    private String unit = "个";

    /** 分类 */
    @Column(nullable = false, length = 30)
    private String category;

    /** 采购价 */
    @Column(precision = 10, scale = 2)
    private BigDecimal purchasePrice;

    /** 供应商 */
    @Column(length = 200)
    private String supplier;

    /** 条码 */
    @Column(length = 100)
    private String barcode;

    /** 批次号 */
    @Column(length = 100)
    private String batchNo;

    /** 当前库存 */
    @Column(nullable = false)
    private int currentStock = 0;

    /** 最低库存预警 */
    private int minStock = 0;

    /** 库位 */
    @Column(length = 50)
    private String location;

    /** ACTIVE, DISABLED */
    @Column(length = 20)
    private String status = "ACTIVE";

    private LocalDateTime createdAt = LocalDateTime.now();
    private LocalDateTime updatedAt = LocalDateTime.now();

    @PreUpdate
    public void preUpdate() { this.updatedAt = LocalDateTime.now(); }
}
