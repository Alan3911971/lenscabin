package com.lenscabin.common.entity;
import jakarta.persistence.*; import lombok.Data; import java.time.LocalDateTime;
@Data @Entity @Table(name = "lc_image_asset")
public class ImageAsset {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
    @Column(nullable=false) private Long storeId;
    @Column(nullable=false,length=500) private String filePath;
    @Column(length=100) private String fileName;
    @Column(length=50) private String category; // BANNER/PRODUCT/BRAND/EVENT
    private Long fileSize; private LocalDateTime createdAt=LocalDateTime.now();
}