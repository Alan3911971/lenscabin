package com.lenscabin.common.entity;

import jakarta.persistence.*;
import lombok.Data;
import java.time.LocalDateTime;

/**
 * 退款审核成员绑定（LC-REFUND 完整版）
 *
 * 门店管理员将指定店员绑定为「退款审核成员」，AI 初审完成后
 * 自动推送审核任务给绑定成员（通知中心定向推送）。
 */
@Data
@Entity
@Table(name = "lc_refund_reviewer",
       uniqueConstraints = @UniqueConstraint(name = "uk_reviewer_store_staff", columnNames = {"storeId", "staffId"}))
public class RefundReviewer {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private Long storeId;

    @Column(nullable = false)
    private Long staffId;      // lc_store_staff.id

    @Column(length = 50)
    private String staffName;  // 冗余展示名

    @Column(length = 50)
    private String phone;      // 冗余联系方式

    private LocalDateTime createdAt = LocalDateTime.now();
}
