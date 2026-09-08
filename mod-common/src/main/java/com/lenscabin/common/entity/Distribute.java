package com.lenscabin.common.entity;

import jakarta.persistence.*;
import java.time.LocalDateTime;

/** 门店分发管理 */
@Entity
@Table(name = "lc_distribute")
public class Distribute {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
    @Column(nullable = false) private Long storeId;
    @Column(nullable = false, length = 100) private String channelName;  // 分发渠道
    @Column(length = 200) private String channelUrl;
    @Column(length = 20) private String distributeType = "CHANNEL"; // CHANNEL / STAFF
    @Column(length = 20) private String status = "ACTIVE";
    private LocalDateTime createdAt = LocalDateTime.now();
    public Long getId() { return id; } public void setId(Long id) { this.id = id; }
    public Long getStoreId() { return storeId; } public void setStoreId(Long storeId) { this.storeId = storeId; }
    public String getChannelName() { return channelName; } public void setChannelName(String channelName) { this.channelName = channelName; }
    public String getChannelUrl() { return channelUrl; } public void setChannelUrl(String channelUrl) { this.channelUrl = channelUrl; }
    public String getDistributeType() { return distributeType; } public void setDistributeType(String distributeType) { this.distributeType = distributeType; }
    public String getStatus() { return status; } public void setStatus(String status) { this.status = status; }
    public LocalDateTime getCreatedAt() { return createdAt; } public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
}
