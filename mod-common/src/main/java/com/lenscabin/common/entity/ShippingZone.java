package com.lenscabin.common.entity;
import jakarta.persistence.*; import lombok.Data; import java.math.BigDecimal;
@Data @Entity @Table(name = "lc_shipping_zone")
public class ShippingZone {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
    @Column(nullable=false) private Long storeId;
    @Column(nullable=false,length=200) private String zoneName;
    @Column(length=500) private String regions; // JSON array of province/city
    @Column(precision=10,scale=2) private BigDecimal baseFee;
    @Column(precision=10,scale=2) private BigDecimal perKgFee;
    @Column(precision=10,scale=2) private BigDecimal freeThreshold; // 满额包邮
    private int estimatedDays=3;
    @Column(length=20) private String status="ACTIVE";
}