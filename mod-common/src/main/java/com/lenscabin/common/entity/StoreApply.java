package com.lenscabin.common.entity;

import jakarta.persistence.*;
import lombok.Data;
import java.time.LocalDateTime;

/**
 * 开店申请（个人申请工厂直营店）。
 * 客户提交姓名 + 手机号即生成记录，免审批；须先具备知遇会员资格（lc_fission_member ACTIVE）。
 * 后台对记录执行开通：分配门店编号、建店、发店主 APP 账号。
 */
@Data
@Entity
@Table(name = "lc_store_apply")
public class StoreApply {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(length = 50)
    private String realName;

    @Column(nullable = false, length = 20, unique = true)
    private String phone;

    private Long userId;

    /** PENDING 待开通 / OPENED 已开通 / REJECTED 已驳回 */
    @Column(nullable = false, length = 20)
    private String status = "PENDING";

    @Column(length = 20)
    private String storeCode;

    private Long storeId;

    @Column(length = 50)
    private String staffUsername;

    @Column(length = 50)
    private String staffPassword;

    @Column(length = 500)
    private String qrcodeUrl;

    @Column(length = 200)
    private String remark;

    private LocalDateTime createdAt = LocalDateTime.now();

    private LocalDateTime openedAt;
}
