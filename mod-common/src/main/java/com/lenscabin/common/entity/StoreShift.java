package com.lenscabin.common.entity;

import jakarta.persistence.*;
import lombok.Data;
import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 交接班管理
 */
@Data
@Entity
@Table(name = "lc_store_shift")
public class StoreShift {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private Long storeId;

    @Column(length = 50)
    private String staffName;
    @Column(length = 20)
    private String shiftType;         // OPEN / CLOSE

    @Column(precision = 12, scale = 2)
    private BigDecimal cashCounted = BigDecimal.ZERO;    // 盘点现金

    @Column(precision = 12, scale = 2)
    private BigDecimal posTotal = BigDecimal.ZERO;       // 收银总额

    @Column(precision = 12, scale = 2)
    private BigDecimal difference = BigDecimal.ZERO;     // 差异

    private int orderCount = 0;       // 订单数量
    private int appointmentCount = 0; // 预约数量
    private int repairCount = 0;      // 维修数量

    @Column(length = 500)
    private String handoverNote;      // 交接备注

    @Column(length = 20)
    private String status = "ACTIVE"; // ACTIVE / CLOSED

    private LocalDateTime shiftTime = LocalDateTime.now();
    private LocalDateTime createdAt = LocalDateTime.now();
}