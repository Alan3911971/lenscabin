package com.lenscabin.common.entity;

import jakarta.persistence.*;
import lombok.Data;
import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 统一用户表（合并商家后台用户SiteUser和C端用户CustomerProfile）
 */
@Data
@Entity
@Table(name = "lc_user")
public class User {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    // ========== 基本信息 ==========
    /** 所属门店ID */
    @Column(name = "site_id")
    private Long siteId;

    /** 用户名（商家后台用户登录用） */
    @Column(length = 100)
    private String username;

    /** 密码（BCrypt加密） */
    @Column(nullable = false, length = 255)
    private String password;

    /** 手机号（唯一约束，防止同一手机号重复注册） */
    @Column(length = 20, unique = true)
    private String phone;

    /** 邮箱 */
    @Column(length = 100)
    private String email;

    /** 头像 */
    @Column(length = 500)
    private String avatar;

    /** 真实姓名 */
    @Column(name = "real_name", length = 50)
    private String realName;

    /** 昵称 */
    @Column(length = 100)
    private String nickname;

    /** 性别 */
    @Column(length = 10)
    private String gender;

    /** 生日 */
    @Column(length = 50)
    private String birthday;

    // ========== 角色权限 ==========
    /** 角色：CUSTOMER(顾客)/ADMIN(超级管理员)/MANAGER(品牌方管理员)/STAFF(店员)/OPTICIAN(验光师)/GUIDE(导购) */
    @Column(length = 50)
    private String role = "CUSTOMER";

    /** 状态：ACTIVE(启用)/DISABLED(禁用) */
    @Column(length = 20)
    private String status = "ACTIVE";

    /** 首次登录强制改密码标志 */
    @Column(name = "must_change_password", nullable = false, columnDefinition = "tinyint(1) default 0")
    private Boolean mustChangePassword = false;

    // ========== 会员信息 ==========
    /** 会员等级：NORMAL/SILVER/GOLD/DIAMOND */
    @Column(name = "member_level", length = 20)
    private String memberLevel = "NORMAL";

    /** 积分 */
    private int points = 0;

    // ========== 微信信息 ==========
    /** 微信unionId（跨公众号/小程序统一） */
    @Column(name = "union_id", length = 100)
    private String unionId;

    /** 公众号openid */
    @Column(length = 100)
    private String openid;

    /** 小程序openid */
    @Column(name = "mini_openid", length = 100)
    private String miniOpenid;

    // ========== 业务信息 ==========
    /** 推荐人用户ID（扫码锁定；将来入会时转为正式直推） */
    @Column(name = "invite_by")
    private Long inviteBy;

    /** 行为标签 */
    @Column(length = 200)
    private String tags;

    /** 人脸特征JSON */
    @Column(name = "face_data", columnDefinition = "TEXT")
    private String faceData;

    /** 试戴偏好JSON: 材质/形状/颜色 */
    @Column(name = "tryon_preference", length = 200)
    private String tryonPreference;

    /** 试戴次数 */
    @Column(name = "total_tryon_count")
    private int totalTryonCount = 0;

    /** 订单数 */
    @Column(name = "total_orders")
    private int totalOrders = 0;

    /** 消费金额 */
    @Column(name = "total_spent", columnDefinition = "DECIMAL(12,2) default 0")
    private BigDecimal totalSpent = BigDecimal.ZERO;

    // ========== 时间信息 ==========
    /** 最后试戴时间 */
    @Column(name = "last_tryon_at")
    private LocalDateTime lastTryonAt;

    /** 最后下单时间 */
    @Column(name = "last_order_at")
    private LocalDateTime lastOrderAt;

    /** 最后访问时间 */
    @Column(name = "last_visit_at")
    private LocalDateTime lastVisitAt;

    /** 创建时间 */
    @Column(name = "created_at")
    private LocalDateTime createdAt = LocalDateTime.now();

    /** 更新时间 */
    @Column(name = "updated_at")
    private LocalDateTime updatedAt = LocalDateTime.now();

    @PreUpdate
    public void preUpdate() { this.updatedAt = LocalDateTime.now(); }
}
