package com.lenscabin.ai.entity;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * AI商品批量上架草稿（明细表）
 */
@Entity
@Table(name = "ai_batch_goods_item_draft")
public class AiBatchGoodsItemDraft {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "draft_id", nullable = false)
    private Long draftId;

    @Column(name = "store_id", nullable = false)
    private Long storeId;

    @Column(name = "product_name", length = 200)
    private String productName;

    @Column(name = "spec", length = 200)
    private String spec;

    @Column(name = "color", length = 100)
    private String color;

    @Column(name = "material", length = 100)
    private String material;

    @Column(name = "shape", length = 50)
    private String shape;

    @Column(name = "brand", length = 100)
    private String brand;

    @Column(name = "category_id")
    private Long categoryId;

    @Column(name = "brand_id")
    private Long brandId;

    @Column(name = "suggested_price", precision = 10, scale = 2)
    private BigDecimal suggestedPrice = BigDecimal.ZERO;

    @Column(name = "actual_price", precision = 10, scale = 2)
    private BigDecimal actualPrice = BigDecimal.ZERO;

    @Column(name = "quantity")
    private Integer quantity = 0;

    @Column(name = "image_url", length = 500)
    private String imageUrl;

    @Column(name = "additional_images", columnDefinition = "TEXT")
    private String additionalImages;

    @Column(name = "description", columnDefinition = "TEXT")
    private String description;

    @Column(name = "parse_confidence", precision = 5, scale = 2)
    private BigDecimal parseConfidence = BigDecimal.ZERO;

    @Column(name = "item_status", length = 20)
    private String itemStatus = "PENDING";

    @Column(name = "item_remark", length = 500)
    private String itemRemark;

    @Column(name = "formal_product_id")
    private Long formalProductId;

    @Column(name = "created_at")
    private LocalDateTime createdAt;

    @Column(name = "updated_at")
    private LocalDateTime updatedAt;

    @PrePersist
    protected void onCreate() {
        createdAt = LocalDateTime.now();
        updatedAt = LocalDateTime.now();
    }

    @PreUpdate
    protected void onUpdate() {
        updatedAt = LocalDateTime.now();
    }

    // Getters and Setters
    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Long getDraftId() { return draftId; }
    public void setDraftId(Long draftId) { this.draftId = draftId; }
    public Long getStoreId() { return storeId; }
    public void setStoreId(Long storeId) { this.storeId = storeId; }
    public String getProductName() { return productName; }
    public void setProductName(String productName) { this.productName = productName; }
    public String getSpec() { return spec; }
    public void setSpec(String spec) { this.spec = spec; }
    public String getColor() { return color; }
    public void setColor(String color) { this.color = color; }
    public String getMaterial() { return material; }
    public void setMaterial(String material) { this.material = material; }
    public String getShape() { return shape; }
    public void setShape(String shape) { this.shape = shape; }
    public String getBrand() { return brand; }
    public void setBrand(String brand) { this.brand = brand; }
    public Long getCategoryId() { return categoryId; }
    public void setCategoryId(Long categoryId) { this.categoryId = categoryId; }
    public Long getBrandId() { return brandId; }
    public void setBrandId(Long brandId) { this.brandId = brandId; }
    public BigDecimal getSuggestedPrice() { return suggestedPrice; }
    public void setSuggestedPrice(BigDecimal suggestedPrice) { this.suggestedPrice = suggestedPrice; }
    public BigDecimal getActualPrice() { return actualPrice; }
    public void setActualPrice(BigDecimal actualPrice) { this.actualPrice = actualPrice; }
    public Integer getQuantity() { return quantity; }
    public void setQuantity(Integer quantity) { this.quantity = quantity; }
    public String getImageUrl() { return imageUrl; }
    public void setImageUrl(String imageUrl) { this.imageUrl = imageUrl; }
    public String getAdditionalImages() { return additionalImages; }
    public void setAdditionalImages(String additionalImages) { this.additionalImages = additionalImages; }
    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }
    public BigDecimal getParseConfidence() { return parseConfidence; }
    public void setParseConfidence(BigDecimal parseConfidence) { this.parseConfidence = parseConfidence; }
    public String getItemStatus() { return itemStatus; }
    public void setItemStatus(String itemStatus) { this.itemStatus = itemStatus; }
    public String getItemRemark() { return itemRemark; }
    public void setItemRemark(String itemRemark) { this.itemRemark = itemRemark; }
    public Long getFormalProductId() { return formalProductId; }
    public void setFormalProductId(Long formalProductId) { this.formalProductId = formalProductId; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
    public LocalDateTime getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(LocalDateTime updatedAt) { this.updatedAt = updatedAt; }
}
