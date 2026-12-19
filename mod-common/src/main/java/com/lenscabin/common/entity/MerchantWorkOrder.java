package com.lenscabin.common.entity;

import jakarta.persistence.*;
import lombok.Data;
import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * 生产工单
 *
 * 从门店配镜单/批发订单自动或手动生成。
 * 可拆分为多个工序（冲压/抛光/电镀/喷漆/组装/磨边）。
 */
@Data
@Entity
@Table(name = "lc_merchant_work_order", indexes = {
    @Index(name = "idx_wo_status", columnList = "factoryId,status")
})
public class MerchantWorkOrder {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private Long factoryId;

    /** 工单号 */
    @Column(nullable = false, length = 50, unique = true)
    private String workOrderNo;

    /** 来源: SPECTACLE_ORDER(配镜单), WHOLESALE(批发), REPAIR(返修) */
    @Column(length = 30)
    private String sourceType;

    /** 来源单号 */
    @Column(length = 50)
    private String sourceNo;

    /** 来源门店 */
    private Long sourceStoreId;

    @Column(length = 100)
    private String productName;

    /** 工单数量 */
    private int totalQty = 1;
    private int completedQty;
    private int defectiveQty;

    /**
     * 状态: PENDING(待排产), RELEASED(已下达), IN_PROCESS(生产中),
     *       COMPLETED(已完成), CLOSED(已关闭), CANCELLED(已取消)
     */
    @Column(nullable = false, length = 20)
    private String status = "PENDING";

    @Column(length = 20)
    private String priority = "NORMAL";  // LOW, NORMAL, HIGH, URGENT

    private LocalDate scheduledDate;
    private LocalDate completedDate;

    /** 当前所在工序序号 */
    private int currentProcessSeq = 0;

    /** 客户名称（批发订单） */
    @Column(length = 200)
    private String customerName;

    /** 结算账期 */
    @Column(length = 10)
    private String settlementPeriod;

    @Column(columnDefinition = "TEXT")
    private String notes;

    @Column(nullable = false, updatable = false)
    private LocalDateTime createdAt = LocalDateTime.now();
    private LocalDateTime updatedAt = LocalDateTime.now();

    @PreUpdate
    public void preUpdate() { this.updatedAt = LocalDateTime.now(); }
}
