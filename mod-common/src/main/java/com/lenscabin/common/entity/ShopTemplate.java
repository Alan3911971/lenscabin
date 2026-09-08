package com.lenscabin.common.entity;
import jakarta.persistence.*; import lombok.Data; import java.time.LocalDateTime;
@Data @Entity @Table(name = "lc_shop_template")
public class ShopTemplate {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
    @Column(nullable=false) private Long storeId;
    @Column(nullable=false,length=200) private String name;
    @Column(length=20) private String templateType; // HOME/PRODUCT/EVENT/CATEGORY
    @Column(columnDefinition="TEXT") private String htmlContent;
    @Column(length=500) private String previewImage;
    @Column(length=20) private String status="DRAFT";
    private LocalDateTime createdAt=LocalDateTime.now();
}