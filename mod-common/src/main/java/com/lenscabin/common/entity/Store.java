package com.lenscabin.common.entity;

import jakarta.persistence.*;
import lombok.Data;
import java.time.LocalDateTime;

@Data
@Entity
@Table(name = "lc_store")
public class Store {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** 门店编号（对外展示与扫码归属用，如 865） */
    @Column(length = 20)
    private String storeCode;

    @Column(nullable = false)
    private Long factoryId;           // 所属商家(对应saas_tenant.id)

    @Column(nullable = false, length = 100)
    private String storeName;         // 门店名称

    @Column(length = 200)
    private String address;           // 门店地址

    @Column(length = 20)
    private String phone;             // 门店电话

    @Column(length = 200)
    private String logo;              // 门店Logo

    @Column(length = 500)
    private String description;       // 门店描述/简介

    @Column(length = 50)
    private String storeType;         // 门店类型: SELF(自营) / SUPPLY(供货) / AGENCY(代理)

    @Column(length = 20)
    private String storeLevel = "B";  // 门店等级: A/B/C

    @Column(length = 20)
    private String businessHours;     // 营业时间

    @Column(length = 200)
    private String location;          // 导航定位(经纬度)

    @Column(length = 20)
    private String status = "ACTIVE"; // ACTIVE / DISABLED

    @Column(length = 128)
    private String bindDomain;           // 门店绑定域名(门店后台入口)

    private LocalDateTime contractStart;  // 合同开始
    private LocalDateTime contractEnd;    // 合同结束

    /**
     * 店主首次登录后台的时间（2026-12-03 新增）。
     * 门店分成观察期起点：首登后 24 小时内产生的订单不结算给店主，防「开通即刷单」。
     * 为 null 表示店主从未登录过，此时一律不结算。
     */
    private LocalDateTime firstLoginAt;

    private LocalDateTime createdAt = LocalDateTime.now();
    private LocalDateTime updatedAt = LocalDateTime.now();

    @PreUpdate
    public void preUpdate() { this.updatedAt = LocalDateTime.now(); }
}