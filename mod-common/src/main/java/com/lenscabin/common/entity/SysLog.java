package com.lenscabin.common.entity;

import jakarta.persistence.*;
import lombok.Data;
import java.time.LocalDateTime;

/**
 * 操作日志（SaaS全局）
 */
@Data
@Entity
@Table(name = "lc_sys_log")
public class SysLog {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(length = 50)
    private String username;

    @Column(length = 50)
    private String module;

    @Column(length = 50)
    private String operation;

    @Column(columnDefinition = "TEXT")
    private String detail;

    @Column(length = 50)
    private String ipAddress;

    @Column(length = 20)
    private String result = "SUCCESS";

    private LocalDateTime createdAt = LocalDateTime.now();
}