package com.lenscabin.common.audit;

import lombok.Data;
import jakarta.persistence.*;
import java.time.LocalDateTime;

/**
 * 审计日志实体（对应 lc_audit_log 表）
 *
 * @author Hermes
 * @since 2026-08-03
 */
@Data
@Entity
@Table(name = "lc_audit_log")
public class AuditLog {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "create_time")
    private LocalDateTime createTime;

    @Column(name = "user_id")
    private Long userId;

    private String username;

    private String ip;

    private String module;

    private String action;

    @Column(name = "resource_type")
    private String resourceType;

    @Column(name = "resource_id")
    private String resourceId;

    private String result;

    private String reason;

    @Column(name = "user_agent")
    private String userAgent;

    @Column(name = "duration_ms")
    private Integer durationMs;

    @Column(name = "extra_json")
    private String extraJson;
}