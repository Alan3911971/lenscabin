package com.lenscabin.common.entity;

import jakarta.persistence.*;
import lombok.Data;
import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 工单工序
 *
 * STAMPING(冲压), POLISHING(抛光), PLATING(电镀),
 * PAINTING(喷漆), ASSEMBLY(组装), EDGING(磨边),
 * OUTSOURCE(外协)
 */
@Data
@Entity
@Table(name = "lc_merchant_wo_process", indexes = {
    @Index(name = "idx_wop_wo", columnList = "workOrderId")
})
public class MerchantWorkOrderProcess {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private Long workOrderId;

    @Column(nullable = false)
    private int processSeq;

    @Column(nullable = false, length = 30)
    private String processType;

    @Column(length = 100)
    private String processName;

    @Column(length = 50)
    private String assignedWorker;

    /** 上报完工数 */
    private int reportedQty;

    /** 合格数 */
    private int approvedQty;

    /** 不良数 */
    private int defectiveQty;

    /** 状态: PENDING, IN_PROCESS, COMPLETED, OUTSOURCED */
    @Column(length = 20)
    private String status = "PENDING";

    // 计件工资
    @Column(precision = 8, scale = 2)
    private BigDecimal unitPrice;

    @Column(precision = 10, scale = 2)
    private BigDecimal wageAmount;

    // 外协
    private boolean outsourced;
    @Column(length = 200)
    private String outsourcedTo;

    @Column(precision = 10, scale = 2)
    private BigDecimal outsourceCost;

    private LocalDateTime startedAt;
    private LocalDateTime completedAt;
    private LocalDateTime createdAt = LocalDateTime.now();
}
