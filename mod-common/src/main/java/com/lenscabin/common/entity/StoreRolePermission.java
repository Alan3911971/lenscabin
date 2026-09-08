package com.lenscabin.common.entity;

import jakarta.persistence.*;
import lombok.Data;
import java.time.LocalDateTime;

/**
 * 门店角色-模块权限配置
 *
 * 定义各角色（MANAGER/STAFF/OPTICIAN）对各功能模块的访问权限。
 * 店长(MANAGER)默认拥有全部权限。
 * 店员(STAFF)和验光师(OPTICIAN)的权限由店长在后台配置。
 */
@Data
@Entity
@Table(name = "lc_store_role_permission", uniqueConstraints = {
    @UniqueConstraint(columnNames = {"storeId", "role", "moduleKey"})
})
public class StoreRolePermission {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private Long storeId;

    /** 角色: MANAGER, STAFF, OPTICIAN */
    @Column(nullable = false, length = 20)
    private String role;

    /** 模块标识, 如: pos, inventory, prescription, pickup, appointment, mavis, report, tryon, member, customer, content, decoration, promotion, service */
    @Column(nullable = false, length = 50)
    private String moduleKey;

    /** 是否允许访问 */
    @Column(nullable = false)
    private boolean allowed = true;

    @Column(updatable = false)
    private LocalDateTime createdAt = LocalDateTime.now();

    private LocalDateTime updatedAt = LocalDateTime.now();

    @PreUpdate
    public void preUpdate() { this.updatedAt = LocalDateTime.now(); }

    public StoreRolePermission() {}

    public StoreRolePermission(Long storeId, String role, String moduleKey, boolean allowed) {
        this.storeId = storeId;
        this.role = role;
        this.moduleKey = moduleKey;
        this.allowed = allowed;
    }
}
