package com.lenscabin.common.entity;

import jakarta.persistence.*;
import lombok.Data;
import java.math.BigDecimal;

/**
 * 产品 BOM 明细
 */
@Data
@Entity
@Table(name = "lc_merchant_bom_item")
public class MerchantBomItem {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private Long factoryId;

    /** BOM编号/产品编号 */
    @Column(nullable = false, length = 50)
    private String bomCode;

    /** 产品名称 */
    @Column(length = 200)
    private String productName;

    /** 物料ID */
    @Column(nullable = false)
    private Long materialId;

    @Column(length = 200)
    private String materialName;

    /** 用量数量 */
    private int quantity = 1;

    @Column(length = 10)
    private String unit;

    /** 工序流程定义(JSON) ["STAMPING","POLISHING","PLATING","ASSEMBLY"] */
    @Column(columnDefinition = "TEXT")
    private String processFlow;

    @Column(length = 20)
    private String status = "ACTIVE";
}
