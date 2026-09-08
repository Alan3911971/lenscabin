package com.lenscabin.common.entity;

import jakarta.persistence.*;
import lombok.Data;
import java.time.LocalDateTime;

/**
 * 库存操作单据（待审核）
 *
 * AI/用户创建入库/出库/盘点操作，附带图片/视频/文件附件，
 * 提交给审核人确认后生成实际库存流水。
 */
@Data
@Entity
@Table(name = "lc_merchant_inv_op", indexes = {
    @Index(name = "idx_invop_status", columnList = "factoryId,status")
})
public class MerchantInventoryOp {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private Long factoryId;

    /** 操作类型: INBOUND, OUTBOUND, STOCKTAKE */
    @Column(nullable = false, length = 20)
    private String opType;

    /** 单据编号（自动生成） */
    @Column(length = 50, unique = true)
    private String opNo;

    /** 操作摘要 */
    @Column(length = 500)
    private String summary;

    /** 物料ID（可为空=全部） */
    private Long materialId;

    @Column(length = 200)
    private String materialName;

    /** 数量 */
    private int quantity;

    /** 附件文件路径（JSON数组: ["url1","url2"]） */
    @Column(columnDefinition = "TEXT")
    private String attachments;

    /** 备注 */
    @Column(length = 500)
    private String remark;

    /** 创建人 */
    @Column(length = 50)
    private String createdBy;

    /** PENDING(待审核), APPROVED(已通过), REJECTED(已驳回) */
    @Column(length = 20)
    private String status = "PENDING";

    /** 审核人 */
    @Column(length = 50)
    private String reviewedBy;

    /** 审核时间 */
    private LocalDateTime reviewedAt;

    /** 审核备注 */
    @Column(length = 500)
    private String reviewRemark;

    @Column(nullable = false, updatable = false)
    private LocalDateTime createdAt = LocalDateTime.now();

    private LocalDateTime updatedAt = LocalDateTime.now();

    @PreUpdate
    public void preUpdate() { this.updatedAt = LocalDateTime.now(); }
}
