package com.lenscabin.common.entity;

import jakarta.persistence.*;
import lombok.Data;
import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 质检记录
 *
 * 类型: FIRST(首检), PATROL(巡检), FINAL(成品检验)
 * 不良分类: SCRATCH(划痕), PRISM(光度偏差),
 *           PLATING(电镀瑕疵), ASSEMBLY(装配缺陷)
 */
@Data
@Entity
@Table(name = "lc_merchant_qc", indexes = {
    @Index(name = "idx_qc_wo", columnList = "workOrderId")
})
public class MerchantQualityInspection {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 50, unique = true)
    private String inspectionNo;

    @Column(nullable = false)
    private Long factoryId;

    @Column(nullable = false)
    private Long workOrderId;

    private Long processId;

    /** FIRST, PATROL, FINAL */
    @Column(nullable = false, length = 20)
    private String inspectionType;

    @Column(length = 50)
    private String inspector;

    private int totalQty;
    private int defectiveQty;

    @Column(precision = 5, scale = 2)
    private BigDecimal defectiveRate;

    /** SCRATCH, PRISM, PLATING, ASSEMBLY, OTHER */
    @Column(length = 30)
    private String defectCategory;

    @Column(columnDefinition = "TEXT")
    private String defectDescription;

    /** PASS, FAIL, REWORK */
    @Column(length = 20)
    private String result;

    /** 追溯: 原料批次 */
    @Column(length = 100)
    private String materialBatchNo;

    private LocalDateTime inspectionDate;

    @Column(columnDefinition = "TEXT")
    private String remark;

    private LocalDateTime createdAt = LocalDateTime.now();
}
