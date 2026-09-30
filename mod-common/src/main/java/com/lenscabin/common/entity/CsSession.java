package com.lenscabin.common.entity;

import jakarta.persistence.*;
import lombok.Data;
import java.time.LocalDateTime;

/**
 * 客服会话（消费者 → LensCabin AI客服/人工客服）
 */
@Data
@Entity
@Table(name = "lc_cs_session",
       indexes = {
           @Index(name = "idx_cs_session_user", columnList = "userId"),
           @Index(name = "idx_cs_session_status", columnList = "status")
       })
public class CsSession {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private Long siteId = 1L;

    /** 会员ID（未登录可为 null） */
    @Column
    private Long userId;

    @Column(length = 100)
    private String userName;

    @Column(length = 20)
    private String phone;

    /** WAITING=待人工 / HUMAN=已转人工 / CLOSED=已关闭 */
    @Column(nullable = false, length = 20)
    private String status = "WAITING";

    /** 接待人工客服（转人工后由后台客服认领时填写） */
    @Column(length = 50)
    private String agentAssigned;

    private LocalDateTime createdAt = LocalDateTime.now();
    private LocalDateTime updatedAt = LocalDateTime.now();

    @PreUpdate
    public void preUpdate() { this.updatedAt = LocalDateTime.now(); }
}
