package com.lenscabin.common.entity;

import jakarta.persistence.*;
import java.time.LocalDateTime;

/** 门店工厂店配置(key-value) */
@Entity
@Table(name = "lc_store_config")
public class StoreConfig {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
    @Column(nullable = false) private Long storeId;
    @Column(nullable = false, length = 100) private String configKey;
    @Column(length = 500) private String configValue;
    @Column(length = 200) private String description;
    private LocalDateTime createdAt = LocalDateTime.now();
    public Long getId() { return id; } public void setId(Long id) { this.id = id; }
    public Long getStoreId() { return storeId; } public void setStoreId(Long storeId) { this.storeId = storeId; }
    public String getConfigKey() { return configKey; } public void setConfigKey(String configKey) { this.configKey = configKey; }
    public String getConfigValue() { return configValue; } public void setConfigValue(String configValue) { this.configValue = configValue; }
    public String getDescription() { return description; } public void setDescription(String description) { this.description = description; }
    public LocalDateTime getCreatedAt() { return createdAt; } public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
}
