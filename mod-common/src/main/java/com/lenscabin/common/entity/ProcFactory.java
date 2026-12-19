package com.lenscabin.common.entity;

import jakarta.persistence.*;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 外发加工厂主档（独立端账号）。
 * <p>与 lc_factory 的区别：lc_factory 是 SaaS 商家租户，这里的才是真正给门店磨镜片的加工厂。
 * 一家加工厂可以绑多个门店（见 {@link ProcFactoryBind}），登录后按绑定关系看各店的单。</p>
 */
@Data
@Entity
@Table(name = "lc_proc_factory")
public class ProcFactory {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** 加工厂编号 */
    @Column(nullable = false, length = 32, unique = true)
    private String factoryNo;

    @Column(nullable = false, length = 100)
    private String factoryName;

    @Column(length = 50)
    private String contactPerson;

    @Column(length = 20)
    private String phone;

    @Column(length = 200)
    private String address;

    /** 登录账号 */
    @Column(nullable = false, length = 64, unique = true)
    private String loginAccount;

    /** 登录密码（BCrypt） */
    @Column(nullable = false, length = 255)
    private String loginPwd;

    /** ACTIVE / DISABLED */
    @Column(nullable = false, length = 20)
    private String status = "ACTIVE";

    @Column(length = 200)
    private String remark;

    private LocalDateTime createdAt = LocalDateTime.now();
    private LocalDateTime updatedAt = LocalDateTime.now();

    @PreUpdate
    public void preUpdate() { this.updatedAt = LocalDateTime.now(); }
}
