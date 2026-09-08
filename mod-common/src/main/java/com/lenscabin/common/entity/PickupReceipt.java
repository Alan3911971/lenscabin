package com.lenscabin.common.entity;

import jakarta.persistence.*;
import lombok.Data;
import java.time.LocalDateTime;

/**
 * 取镜电子签收单 (PH1-20 §1.2)
 * 与配镜单 1:1 (uk_order 幂等, 重复提交返回已有单据)。
 * 签收流程含电子签收(签名/照片) + 验配确认(度数复核)。
 */
@Data
@Entity
@Table(name = "lc_pickup_receipt")
public class PickupReceipt {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private Long orderId;                // 配镜单ID

    @Column(nullable = false)
    private Long storeId;                // 门店ID

    @Column(nullable = false, length = 50)
    private String signerName;           // 签收人

    @Column(length = 20)
    private String signerRelation = "SELF"; // SELF本人 / FAMILY家属 / FRIEND朋友

    @Column(length = 4)
    private String idCardLast4;          // 证件后4位(代取必填)

    @Column(length = 255)
    private String signatureImg;         // 手写签名图片路径(uploads/sign/)

    @Column(length = 255)
    private String photoImg;             // 现场照片路径(可选)

    @Column(nullable = false)
    private Long verifiedBy;             // 经办店员ID

    @Column(length = 50)
    private String verifiedByName;       // 经办店员姓名

    @Column(name = "prescription_check")
    private Integer prescriptionCheck = 0; // 验配确认: 0未做 / 1通过 / 2调整

    @Column(length = 500)
    private String checkNotes;           // 验配备注(佩戴不适等)

    private LocalDateTime createdAt = LocalDateTime.now();
}
