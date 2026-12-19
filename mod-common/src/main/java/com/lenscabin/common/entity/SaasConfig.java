package com.lenscabin.common.entity;

import jakarta.persistence.*;
import lombok.Data;
import java.time.LocalDateTime;

/**
 * SaaS系统配置
 */
@Data
@Entity
@Table(name = "lc_saas_config")
public class SaasConfig {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(length = 100)
    private String configKey;
    @Column(columnDefinition = "TEXT")
    private String configValue;
    @Column(length = 200)
    private String description;
    private LocalDateTime updatedAt = LocalDateTime.now();

    @PreUpdate
    public void preUpdate() { this.updatedAt = LocalDateTime.now(); }
}