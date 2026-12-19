package com.lenscabin.common.entity;

import jakarta.persistence.*;
import lombok.Data;
import java.time.LocalDateTime;

@Data
@Entity
@Table(name = "lc_site_user")
public class SiteUser {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private Long siteId;

    @Column(nullable = false, length = 100)
    private String username;

    @Column(nullable = false, length = 255)
    private String password;     // BCrypt 加密

    @Column(length = 100)
    private String email;

    @Column(length = 20)
    private String phone;

    @Column(length = 200)
    private String avatar;

    @Column(length = 50)
    private String role = "USER"; // USER, ADMIN, FACTORY_ADMIN, STORE_MANAGER, etc.

    @Column(length = 20)
    private String status = "ACTIVE";

    /** 首次登录强制改密码标志 */
    @Column(name = "must_change_password", nullable = false, columnDefinition = "tinyint(1) default 0")
    private Boolean mustChangePassword = false;

    private LocalDateTime createdAt = LocalDateTime.now();
    private LocalDateTime updatedAt = LocalDateTime.now();

    @PreUpdate
    public void preUpdate() { this.updatedAt = LocalDateTime.now(); }
}