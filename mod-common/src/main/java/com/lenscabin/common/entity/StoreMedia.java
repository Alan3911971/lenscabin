package com.lenscabin.common.entity;

import jakarta.persistence.*;
import java.time.LocalDateTime;

/** 门店图片空间素材 */
@Entity
@Table(name = "lc_store_media")
public class StoreMedia {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
    @Column(nullable = false) private Long storeId;
    @Column(nullable = false, length = 200) private String name;
    @Column(length = 500) private String url;
    @Column(length = 20) private String mediaType = "IMAGE"; // IMAGE / VIDEO
    @Column(length = 20) private String status = "ACTIVE";
    private LocalDateTime createdAt = LocalDateTime.now();
    public Long getId() { return id; } public void setId(Long id) { this.id = id; }
    public Long getStoreId() { return storeId; } public void setStoreId(Long storeId) { this.storeId = storeId; }
    public String getName() { return name; } public void setName(String name) { this.name = name; }
    public String getUrl() { return url; } public void setUrl(String url) { this.url = url; }
    public String getMediaType() { return mediaType; } public void setMediaType(String mediaType) { this.mediaType = mediaType; }
    public String getStatus() { return status; } public void setStatus(String status) { this.status = status; }
    public LocalDateTime getCreatedAt() { return createdAt; } public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
}
