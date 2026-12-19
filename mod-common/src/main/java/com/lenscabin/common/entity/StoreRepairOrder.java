package com.lenscabin.common.entity;

import jakarta.persistence.*;
import lombok.Data;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * 售后维修单 (PH1-20 §2)
 * 状态机: RECEIVED → IN_REPAIR → DONE → PICKED; 任意非终态可 CANCELLED。
 * DONE 时触发取件通知。保修期内(原单下单 12 个月内)强制 fee=0。
 */
@Data
@Entity
@Table(name = "lc_repair_order")
public class StoreRepairOrder {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 32)
    private String repairNo;             // 维修单号 R+yyyyMMdd+4位序号

    @Column(nullable = false)
    private Long storeId;                // 门店ID

    private Long orderId;                // 原配镜单(无单维修可为空)
    private Long memberId;               // 会员ID

    @Column(nullable = false, length = 50)
    private String consumerName;         // 消费者姓名

    @Column(nullable = false, length = 20)
    private String consumerPhone;        // 消费者电话

    @Column(nullable = false, length = 20)
    private String repairType;           // ADJUST调整 / CLEAN清洗 / SCREW螺丝 / LENS_REPLACE换片 / FRAME_REPAIR架修 / OTHER

    @Column(length = 500)
    private String frameIssue;           // 镜架问题描述

    @Column(length = 500)
    private String lensIssue;            // 镜片问题描述

    @Column(precision = 10, scale = 2)
    private BigDecimal fee = BigDecimal.ZERO; // 维修费用(免费项为0)

    private Integer warranty = 0;        // 是否保修期内 0否/1是(保修内强制fee=0)

    @Column(length = 20)
    private String status = "RECEIVED";  // RECEIVED / IN_REPAIR / DONE / PICKED / CANCELLED

    private LocalDate expectedDone;      // 预计完成日期

    private LocalDateTime finishedAt;    // 完成时间
    private LocalDateTime pickedAt;      // 取件时间

    @Column(length = 50)
    private String pickedBy;             // 取件人

    @Column(nullable = false)
    private Long staffId;                // 经办店员ID

    @Column(length = 50)
    private String staffName;            // 经办店员姓名

    @Column(length = 20)
    private String notifyStatus = "NONE"; // NONE / PENDING_CHANNEL / SENT (取件通知)

    @Column(length = 255)
    private String beforeImg;            // 维修前照片

    @Column(length = 255)
    private String afterImg;             // 维修后照片

    @Column(length = 500)
    private String notes;                // 备注

    private LocalDateTime createdAt = LocalDateTime.now();
    private LocalDateTime updatedAt = LocalDateTime.now();

    @PreUpdate
    public void preUpdate() { this.updatedAt = LocalDateTime.now(); }
}
