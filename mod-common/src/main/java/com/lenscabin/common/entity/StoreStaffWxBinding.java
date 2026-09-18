package com.lenscabin.common.entity;

import jakarta.persistence.*;
import lombok.Data;
import java.time.LocalDateTime;

/**
 * 员工微信公众号绑定
 * <p>员工个人微信关注门店公众号后，通过 openid 与员工(StoreStaff)建立绑定关系，
 * 员工在微信里直接发消息即可与 Agent 对话下单。</p>
 */
@Data
@Entity
@Table(name = "lc_staff_wx_binding")
public class StoreStaffWxBinding {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private Long storeId;

    @Column(nullable = false)
    private Long staffId;

    @Column(nullable = false, length = 64)
    private String openid;

    @Column(nullable = false, length = 64)
    private String wxAppid;

    @Column(length = 20)
    private String status = "ACTIVE";   // ACTIVE / UNBOUND

    private LocalDateTime bindAt;
    private LocalDateTime unbindAt;
    private LocalDateTime createdAt = LocalDateTime.now();
    private LocalDateTime updatedAt = LocalDateTime.now();

    @PreUpdate
    public void preUpdate() { this.updatedAt = LocalDateTime.now(); }
}
