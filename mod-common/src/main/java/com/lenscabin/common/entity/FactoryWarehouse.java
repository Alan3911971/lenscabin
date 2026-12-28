package com.lenscabin.common.entity;

import jakarta.persistence.*;
import lombok.Data;
import java.time.LocalDateTime;

/**
 * 商家总仓（2026-12-28，LC-INB-BOARD-1228）。
 *
 * 业务口径（用户明确）：总仓库以商家为单位，一个商家有且只有一个总仓；
 * 新建一个商家就是该商家的新总仓。因此 factory_id 唯一，不做「自由新建多个仓库」。
 * 门店仓仍沿用既有口径「每个门店都是一个独立仓库」（lc_store），在入库页作为可选项并列展示。
 *
 * 建档方式：新建商家后首次进入商家后台「入库管理 / 新增入库」时，由 MerchantInboundController
 * 幂等确保该商家总仓存在；同时提供 POST /warehouse/create 显式建档入口（同样幂等）。
 * 生产 jpa.hibernate.ddl-auto=update 会自动建表，无需手写 DDL。
 */
@Data
@Entity
@Table(name = "lc_factory_warehouse")
public class FactoryWarehouse {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** 所属商家（lc_factory.id），唯一：一个商家一个总仓 */
    @Column(nullable = false, unique = true)
    private Long factoryId;

    @Column(nullable = false, length = 100)
    private String warehouseName;

    @Column(length = 50)
    private String warehouseCode;

    @Column(length = 20)
    private String status = "ACTIVE";

    @Column(length = 200)
    private String remark;

    private LocalDateTime createdAt = LocalDateTime.now();
    private LocalDateTime updatedAt = LocalDateTime.now();

    @PreUpdate
    public void preUpdate() { this.updatedAt = LocalDateTime.now(); }
}
