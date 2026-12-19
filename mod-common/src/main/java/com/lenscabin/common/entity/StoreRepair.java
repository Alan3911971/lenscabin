package com.lenscabin.common.entity;

import jakarta.persistence.*;
import lombok.Data;
import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 门店售后维修服务
 */
@Data
@Entity
@Table(name = "lc_store_repair")
public class StoreRepair {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private Long storeId;

    private Long orderId;           // 关联配镜单
    @Column(length = 50)
    private String repairType;      // FRAME_ADJUST / LENS_REPLACE / NOSE_PAD / SCREW / CLEANING / OTHER

    @Column(length = 200)
    private String problemDesc;     // 问题描述

    @Column(length = 200)
    private String customerName;
    @Column(length = 20)
    private String customerPhone;

    @Column(length = 20)
    private String status = "RECEIVED"; // RECEIVED / PROCESSING / WAITING_PARTS / COMPLETED / PICKED_UP

    @Column(length = 200)
    private String solutionDesc;    // 处理方案

    private BigDecimal repairCost = BigDecimal.ZERO; // 维修费

    @Column(length = 50)
    private String handledBy;       // 处理人

    private LocalDateTime completedAt;
    private LocalDateTime createdAt = LocalDateTime.now();
    private LocalDateTime updatedAt = LocalDateTime.now();

    @PreUpdate
    public void preUpdate() { this.updatedAt = LocalDateTime.now(); }
}