package com.lenscabin.common.entity;

import jakarta.persistence.*;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 加工厂 ↔ 门店绑定。
 * 一家加工厂可以接多个门店的活，一家门店也可以挂多家厂（其中一家为默认）。
 */
@Data
@Entity
@Table(name = "lc_proc_factory_bind",
        uniqueConstraints = @UniqueConstraint(name = "uk_pf_store",
                columnNames = {"proc_factory_id", "store_id"}))
public class ProcFactoryBind {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "proc_factory_id", nullable = false)
    private Long procFactoryId;

    /** 商家租户 lc_factory.id */
    private Long tenantId;

    /** 门店 lc_store.id */
    private Long storeId;

    /** 门店名称快照（厂端列表直接显示，省一次 join） */
    @Column(length = 100)
    private String storeName;

    /** 1 = 该门店默认送这家厂 */
    @Column(nullable = false)
    private Integer isDefault = 0;

    /**
     * 该厂对这家门店的加工单价（元/副）。null = 还没谈价。
     * 谈价是「这家厂对这家店」的事，所以价挂在绑定关系上，不在厂上也不在店上。
     */
    @Column(name = "unit_price", precision = 10, scale = 2)
    private java.math.BigDecimal unitPrice;

    /** 价格备注：如「不含开槽」「加硬另计 3 元」 */
    @Column(name = "price_note", length = 200)
    private String priceNote;

    @Column(nullable = false, length = 20)
    private String status = "ACTIVE";

    private LocalDateTime createdAt = LocalDateTime.now();
}
