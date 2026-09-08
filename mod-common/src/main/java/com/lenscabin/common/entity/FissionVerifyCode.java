package com.lenscabin.common.entity;
import jakarta.persistence.*;
import lombok.Data;
import java.time.LocalDateTime;
/** 297礼包核销码 */
@Data @Entity @Table(name = "lc_fission_verify_code")
public class FissionVerifyCode {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
    @Column(nullable=false, length=50) private String orderNo;
    @Column(nullable=false) private Long userId;
    @Column(nullable=false) private Long planId;
    @Column(nullable=false) private Long productId;
    @Column(length=200) private String productName;
    @Column(nullable=false, length=32, unique=true) private String code;
    @Column(columnDefinition = "TEXT") private String qrCode;
    @Column(length=20) private String status = "UNUSED";
    @Column(length=20) private String validType = "LONG";
    private LocalDateTime expireAt;
    private LocalDateTime usedAt;
    private Long usedStoreId;
    private Long usedStaffId;
    private Long shareToUserId;
    private LocalDateTime createdAt = LocalDateTime.now();
}
