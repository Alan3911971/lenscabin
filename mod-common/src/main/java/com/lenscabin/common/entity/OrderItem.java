package com.lenscabin.common.entity;

import jakarta.persistence.*;
import lombok.Data;
import java.math.BigDecimal;
import java.time.LocalDateTime;

@Data
@Entity
@Table(name = "lc_order_item")
public class OrderItem {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private Long orderId;

    @Column(length = 50)
    private String itemType;            // FRAME / LENS / PROCESSING

    private Long frameId;
    @Column(length = 100)
    private String frameName;
    private String frameImage;

    private Long lensId;
    @Column(length = 100)
    private String lensName;

    @Column(length = 50)
    private String material; // 材质（钛合金/TR90/板材/金属）

    private Integer quantity = 1;

    @Column(precision = 10, scale = 2)
    private BigDecimal price;

    @Column(precision = 10, scale = 2)
    private BigDecimal subtotal;
}