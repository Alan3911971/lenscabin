package com.lenscabin.common.entity;

import jakarta.persistence.*;
import lombok.Data;
import java.time.LocalDateTime;

/**
 * 门店预约管理
 * 支持试戴预约、验光预约、取镜预约
 */
@Data
@Entity
@Table(name = "lc_store_appointment")
public class StoreAppointment {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private Long storeId;

    @Column(length = 30)
    private String appointmentType;    // TRYON / OPTOMETRY / PICKUP

    private Long memberId;             // 会员ID
    @Column(length = 50)
    private String memberName;
    @Column(length = 20)
    private String memberPhone;

    private LocalDateTime appointmentTime;

    @Column(length = 200)
    private String remark;

    @Column(length = 20)
    private String status = "PENDING"; // PENDING / CONFIRMED / COMPLETED / CANCELLED / NO_SHOW

    @Column(length = 50)
    private String canceledReason;

    private LocalDateTime createdAt = LocalDateTime.now();
    private LocalDateTime updatedAt = LocalDateTime.now();

    @PreUpdate
    public void preUpdate() { this.updatedAt = LocalDateTime.now(); }
}