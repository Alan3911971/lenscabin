package com.lenscabin.common.entity;

import jakarta.persistence.*;
import lombok.Data;
import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 客户档案
 *
 * 商家(工厂)的批发客户/门店客户信息。
 */
@Data
@Entity
@Table(name = "lc_merchant_customer")
public class MerchantCustomer {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private Long factoryId;

    /** 客户名称 */
    @Column(nullable = false, length = 200)
    private String customerName;

    /** 联系人 */
    @Column(length = 50)
    private String contactPerson;

    /** 联系电话 */
    @Column(length = 20)
    private String phone;

    /** 地址 */
    @Column(length = 500)
    private String address;

    /** 结算账期: 月结30天/现结/货到付款 */
    @Column(length = 30)
    private String settlementPeriod = "月结30天";

    /** 累计交易额 */
    @Column(precision = 12, scale = 2)
    private BigDecimal totalAmount = BigDecimal.ZERO;

    /** 累计订单数 */
    private int totalOrders = 0;

    /** 备注 */
    @Column(length = 500)
    private String remark;

    @Column(length = 20)
    private String status = "ACTIVE";

    private LocalDateTime createdAt = LocalDateTime.now();
    private LocalDateTime updatedAt = LocalDateTime.now();

    @PreUpdate
    public void preUpdate() { this.updatedAt = LocalDateTime.now(); }
}
