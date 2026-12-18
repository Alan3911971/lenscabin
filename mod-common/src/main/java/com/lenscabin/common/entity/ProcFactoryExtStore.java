package com.lenscabin.common.entity;

import jakarta.persistence.*;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 加工厂「外协门店」：不在 LensCabin 平台里的送镜店（2026-12-01）。
 *
 * <p><b>为什么单独一张表</b>：{@code lc_proc_factory_bind} 绑的是平台门店，
 * 必须带 tenant_id / store_id，门店 App 才能按绑定关系派单。加工厂接的
 * 「平台外的店」没有这些，硬塞进 bind 会让门店端派单选到一个不存在的店。
 * 所以外协店自成一表，只服务加工厂自己的接单与月结。</p>
 *
 * <p>单价语义与平台门店一致：这副活做完，这家店付加工厂几元，按月结。</p>
 */
@Data
@Entity
@Table(name = "lc_proc_factory_ext_store",
        uniqueConstraints = @UniqueConstraint(name = "uk_factory_extstore",
                columnNames = {"proc_factory_id", "store_name"}))
public class ProcFactoryExtStore {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "proc_factory_id", nullable = false)
    private Long procFactoryId;

    @Column(name = "store_name", nullable = false, length = 100)
    private String storeName;

    @Column(length = 50)
    private String contact;

    @Column(length = 30)
    private String phone;

    /** 结算单价（元/副） */
    @Column(name = "unit_price", precision = 10, scale = 2)
    private BigDecimal unitPrice;

    @Column(name = "price_note", length = 200)
    private String priceNote;

    @Column(length = 200)
    private String remark;

    @Column(nullable = false, length = 20)
    private String status = "ACTIVE";

    @Column(name = "created_at")
    private LocalDateTime createdAt = LocalDateTime.now();

    @Column(name = "updated_at")
    private LocalDateTime updatedAt = LocalDateTime.now();
}
