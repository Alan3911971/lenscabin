package com.lenscabin.common.entity;

import jakarta.persistence.*;
import lombok.Data;
import java.math.BigDecimal;
import java.time.LocalDateTime;

@Data
@Entity
@Table(name = "lc_order")
public class Order {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true, length = 50)
    private String orderNo;      // 订单号

    @Column(nullable = false)
    private Long siteId;

    @Column(nullable = false)
    private Long userId;

    @Column(length = 20)
    private String phone; // 下单手机号（网站会员）

    @Column(length = 50)
    private String receiverName; // 收件人姓名

    @Column(length = 255)
    private String shippingAddress;

    @Column(nullable = false, precision = 10, scale = 2)
    private BigDecimal totalAmount;

    @Column(length = 20)
    private String status = "PENDING"; // PENDING, PAID, SHIPPED, DELIVERED, CANCELLED
    /** 新用户首单优惠金额（营销中心「首单优惠」活动自动折扣，无优惠为 0） */
    @Column(precision=10, scale=2) private BigDecimal discountAmount = BigDecimal.ZERO;
    /** 该订单是否享受了首单优惠：1 是 / 0 否 */
    private Integer isFirstOrder = 0;

    private LocalDateTime payTime; // 支付时间

    @Column(length = 64)
    private String transactionId; // 支付交易号

    @Column(length = 50)
    private String paymentMethod;

    @Column(length = 20)
    private String fulfillmentType = "delivery"; // delivery 快递配送 / self_pickup 到店自提

    @Column(length = 100)
    private String pickupStore;   // 自提门店

    @Column(length = 30)
    private String processingStatus = "PENDING"; // PENDING待加工/PROCESSING加工中/QC质检中/SHIPPED已发货/DONE已完成

    @Column(length = 50)
    private String expressCompany; // 物流公司

    @Column(length = 100)
    private String expressNo;      // 物流单号

    private LocalDateTime shippedAt; // 发货时间

    @Column(length = 20)
    private String rSph; // 右眼球镜
    @Column(length = 20)
    private String rCyl; // 右眼散光
    @Column(length = 20)
    private String rAxis; // 右眼轴位
    @Column(length = 20)
    private String lSph; // 左眼球镜
    @Column(length = 20)
    private String lCyl; // 左眼散光
    @Column(length = 20)
    private String lAxis; // 左眼轴位
    @Column(length = 20)
    private String pd; // 瞳距

    private LocalDateTime createdAt = LocalDateTime.now();
    private LocalDateTime updatedAt = LocalDateTime.now();

    @PreUpdate
    public void preUpdate() { this.updatedAt = LocalDateTime.now(); }
}
