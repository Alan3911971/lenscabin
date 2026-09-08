package com.lenscabin.common.entity;
import jakarta.persistence.*;
import lombok.Data;
import java.time.LocalDateTime;
/** 297礼包商品关联 */
@Data @Entity @Table(name = "lc_fission_plan_product")
public class FissionPlanProduct {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
    @Column(nullable=false) private Long planId;
    @Column(nullable=false) private Long productId;
    @Column(length=200) private String productName;
    private Integer sortOrder = 0;
    private LocalDateTime createdAt = LocalDateTime.now();
}
