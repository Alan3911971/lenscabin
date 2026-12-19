package com.lenscabin.common.entity;

import jakarta.persistence.*;
import lombok.Data;
import java.time.LocalDateTime;

/**
 * 门店库存操作日志（入库/出库/盘点/报损）
 */
@Data
@Entity
@Table(name = "lc_store_inventory_log")
public class StoreInventoryLog {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private Long storeId;

    @Column(nullable = false)
    private Long frameId;

    @Column(length = 200)
    private String frameName;

    @Column(nullable = false, length = 20)
    private String operationType;   // INBOUND / OUTBOUND / STOCKTAKE / DAMAGE / RETURN

    private int quantity;           // 正=入库, 负=出库
    private int beforeQuantity;     // 操作前库存
    private int afterQuantity;      // 操作后库存

    @Column(length = 500)
    private String remark;

    @Column(length = 50)
    private String operator;        // 操作员

    @Column(length = 20)
    private String status = "ACTIVE";

    private LocalDateTime createdAt = LocalDateTime.now();
}