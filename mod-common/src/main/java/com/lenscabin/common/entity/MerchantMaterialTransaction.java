package com.lenscabin.common.entity;

import jakarta.persistence.*;
import lombok.Data;
import java.time.LocalDateTime;

/**
 * 物料流水 — 出入库/调拨/盘点/报损
 */
@Data
@Entity
@Table(name = "lc_merchant_material_tx", indexes = {
    @Index(name = "idx_tx_material", columnList = "materialId"),
    @Index(name = "idx_tx_type", columnList = "type")
})
public class MerchantMaterialTransaction {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private Long factoryId;

    @Column(nullable = false)
    private Long materialId;

    @Column(length = 100)
    private String materialName;

    /** INBOUND(入库), OUTBOUND(出库), TRANSFER(调拨), STOCKTAKE(盘点), DAMAGE(报损) */
    @Column(nullable = false, length = 20)
    private String type;

    private int quantity;         // 正=入库/增加, 负=出库/减少
    private int beforeQuantity;
    private int afterQuantity;

    /** 关联单据号（工单号/采购单号） */
    @Column(length = 100)
    private String referenceNo;

    @Column(length = 100)
    private String batchNo;

    @Column(length = 50)
    private String operator;

    @Column(length = 500)
    private String remark;

    @Column(nullable = false, updatable = false)
    private LocalDateTime createdAt = LocalDateTime.now();
}
