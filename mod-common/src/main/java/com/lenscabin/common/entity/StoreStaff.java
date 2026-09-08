package com.lenscabin.common.entity;

import jakarta.persistence.*;
import lombok.Data;
import java.time.LocalDateTime;

@Data
@Entity
@Table(name = "lc_store_staff")
public class StoreStaff {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private Long storeId;

    @Column(nullable = false, length = 50)
    private String username;

    @Column(nullable = false)
    private String password;          // BCrypt

    @Column(length = 50)
    private String realName;

    @Column(length = 20)
    private String phone;

    @Column(length = 20)
    private String role;              // MANAGER(店长) / STAFF(店员) / OPTICIAN(验光师) / GUIDE

    @Column(length = 20)
    private String status = "ACTIVE";
    private Long guideProfileId;  // 关联导购档案

    /** 首次登录强制改密码标志 */
    @Column(name = "must_change_password", nullable = false, columnDefinition = "tinyint(1) default 0")
    private Boolean mustChangePassword = false;

    private LocalDateTime createdAt = LocalDateTime.now();
    private LocalDateTime updatedAt = LocalDateTime.now();

    @PreUpdate
    public void preUpdate() { this.updatedAt = LocalDateTime.now(); }
}