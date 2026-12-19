package com.lenscabin.common.entity;

import jakarta.persistence.*;
import lombok.Data;
import java.math.BigDecimal;
import java.time.LocalDateTime;

@Data
@Entity
@Table(name = "lc_store_member")
public class StoreMember {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private Long storeId;

    @Column(length = 50)
    private String name;

    @Column(length = 20)
    private String phone;

    @Column(length = 100)
    private String wechatOpenid;

    @Column(length = 100)
    private String wechatNickname;

    @Column(length = 500)
    private String wechatAvatar;

    @Column(length = 10)
    private String gender;

    @Column(length = 20)
    private String memberLevel = "NORMAL";  // NORMAL / SILVER / GOLD / PLATINUM (历史数据可能为 DIAMOND, 等价 PLATINUM)

    private Integer points = 0;             // 积分

    @Column(length = 200)
    private String tags;                    // 标签(逗号分隔)

    @Column(length = 20)
    private String status = "ACTIVE";

    @Column(length = 20)
    private String channel = "MANUAL";      // 渠道: ONLINE(线上) / TRYON(试戴舱) / MANUAL(手动添加) / OFFLINE(线下)

    private Long userId;                    // 关联 lc_site_user.id (可空)

    @Column(length = 500)
    private String shippingAddress;         // 发货地址

    private LocalDateTime lastVisitAt;      // 最后到店时间
    private LocalDateTime createdAt = LocalDateTime.now();
    private LocalDateTime updatedAt = LocalDateTime.now();

    @PreUpdate
    public void preUpdate() { this.updatedAt = LocalDateTime.now(); }
}