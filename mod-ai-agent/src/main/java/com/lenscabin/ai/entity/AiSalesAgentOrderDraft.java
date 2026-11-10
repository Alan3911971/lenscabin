package com.lenscabin.ai.entity;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 开单辅助 Agent 预开单草稿（表 ai_sales_agent_order_draft）
 *
 * <p>链路：AI 识别（验光单照片 / 语音口述 / 文字）→ 写入本表（PENDING）→ 店员确认 →
 * 调 /merchant/api/ai-pay/native 建正式订单 → 回填 formal_order_id + pay_qr_code。</p>
 *
 * <p>红线：本表只存「草稿」，不是正式订单。Agent 不得自行生成正式订单、不得自行收款
 * （边界见 OrderAssistAgent.checkBoundary）。</p>
 *
 * <p>draft_status 取值：PENDING 待确认 / CONFIRMED 已确认待支付 / PAID 已支付 /
 * REJECTED 已驳回 / CANCELLED 已取消。注意 CONFIRMED 不等于 APPLIED——
 * 开单草稿确认后还要收款才算完。</p>
 */
@Entity
@Table(name = "ai_sales_agent_order_draft")
public class AiSalesAgentOrderDraft {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "store_id", nullable = false)
    private Long storeId;

    @Column(name = "factory_id")
    private Long factoryId;

    @Column(name = "agent_type", length = 50)
    private String agentType = "ORDER_ASSIST";

    @Column(name = "draft_status", length = 20)
    private String draftStatus = "PENDING";

    @Column(name = "audit_admin_id")
    private Long auditAdminId;

    @Column(name = "audit_remark", length = 500)
    private String auditRemark;

    @Column(name = "audit_time")
    private LocalDateTime auditTime;

    /** 录入店员 id，对应 lc_store_staff.id */
    @Column(name = "created_by")
    private Long createdBy;

    @Column(name = "created_at")
    private LocalDateTime createdAt = LocalDateTime.now();

    @Column(name = "updated_at")
    private LocalDateTime updatedAt = LocalDateTime.now();

    @Column(name = "customer_name", length = 100)
    private String customerName;

    @Column(name = "customer_phone", length = 20)
    private String customerPhone;

    /** 顾客面部照片 URL（试镜用） */
    @Column(name = "customer_photo", length = 500)
    private String customerPhoto;

    /** 验光处置单 JSON：{leftSph,leftCyl,leftAxis,rightSph,rightCyl,rightAxis,pd,add} */
    @Column(name = "prescription", columnDefinition = "TEXT")
    private String prescription;

    /** 验光单照片 URL —— 拍照识别的证据留存，事后可核对 AI 是否读错度数 */
    @Column(name = "prescription_image", length = 500)
    private String prescriptionImage;

    @Column(name = "frame_id")
    private Long frameId;

    @Column(name = "frame_name", length = 200)
    private String frameName;

    @Column(name = "frame_price", precision = 10, scale = 2)
    private BigDecimal framePrice = BigDecimal.ZERO;

    @Column(name = "lens_id")
    private Long lensId;

    @Column(name = "lens_name", length = 200)
    private String lensName;

    @Column(name = "lens_price", precision = 10, scale = 2)
    private BigDecimal lensPrice = BigDecimal.ZERO;

    @Column(name = "processing_fee", precision = 10, scale = 2)
    private BigDecimal processingFee = BigDecimal.ZERO;

    @Column(name = "discount_amount", precision = 10, scale = 2)
    private BigDecimal discountAmount = BigDecimal.ZERO;

    /** 折扣原因 —— Agent 不得自行打折，必须留原因 */
    @Column(name = "discount_reason", length = 500)
    private String discountReason;

    @Column(name = "total_amount", precision = 10, scale = 2)
    private BigDecimal totalAmount = BigDecimal.ZERO;

    @Column(name = "guide_id")
    private Long guideId;

    @Column(name = "guide_name", length = 100)
    private String guideName;

    /** 推荐理由 —— Agent 被禁止自行推荐，此字段只允许人工填写 */
    @Column(name = "recommend_reason", columnDefinition = "TEXT")
    private String recommendReason;

    /** 确认后生成的正式订单 id（回填） */
    @Column(name = "formal_order_id")
    private Long formalOrderId;

    /** 付款二维码内容/URL（回填） */
    @Column(name = "pay_qr_code", length = 500)
    private String payQrCode;

    /* ===== 2026-10-22 拍照按编码开单 + 缺项回传 + 整单确认（新增 7 列，DDL 已上生产）===== */

    /**
     * 商品数组 JSON：[{"code":"LC-001","qty":1}, ...]
     * <p>拍照识别商品标签/小票时由 Agent 输出；旧格式（frameName/lensName 两个字符串）
     * 没有本字段，confirm() 会自动退化按名称匹配，向后兼容。</p>
     */
    @Column(name = "items_json", columnDefinition = "TEXT")
    private String itemsJson;

    /** 取镜方式：STORE_PICKUP 到店自取 / AGENT_DELIVERY 代发货 / EXPRESS 快递 */
    @Column(name = "pickup_method", length = 20)
    private String pickupMethod;

    /** 收货地址：代发货/快递必填（缺地址不许确认，见 confirm() 三道校验） */
    @Column(name = "shipping_address", length = 500)
    private String shippingAddress;

    /** 支付方式：WECHAT 微信扫码（当前唯一可用；余额支付下期） */
    @Column(name = "payment_method", length = 20)
    private String paymentMethod;

    /** 整单确认时命中的套餐ID（lc_prescription_package.id，未命中为 null） */
    @Column(name = "package_id")
    private Long packageId;

    /** 整单确认人（lc_store_staff.id）—— 整单确认必须留痕，不能只靠前端弹窗 */
    @Column(name = "confirmed_by")
    private Long confirmedBy;

    /** 整单确认时间 */
    @Column(name = "confirmed_at")
    private LocalDateTime confirmedAt;

    public String getItemsJson() { return itemsJson; }
    public void setItemsJson(String itemsJson) { this.itemsJson = itemsJson; }
    public String getPickupMethod() { return pickupMethod; }
    public void setPickupMethod(String pickupMethod) { this.pickupMethod = pickupMethod; }
    public String getShippingAddress() { return shippingAddress; }
    public void setShippingAddress(String shippingAddress) { this.shippingAddress = shippingAddress; }
    public String getPaymentMethod() { return paymentMethod; }
    public void setPaymentMethod(String paymentMethod) { this.paymentMethod = paymentMethod; }
    public Long getPackageId() { return packageId; }
    public void setPackageId(Long packageId) { this.packageId = packageId; }
    public Long getConfirmedBy() { return confirmedBy; }
    public void setConfirmedBy(Long confirmedBy) { this.confirmedBy = confirmedBy; }
    public LocalDateTime getConfirmedAt() { return confirmedAt; }
    public void setConfirmedAt(LocalDateTime confirmedAt) { this.confirmedAt = confirmedAt; }
    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Long getStoreId() { return storeId; }
    public void setStoreId(Long storeId) { this.storeId = storeId; }
    public Long getFactoryId() { return factoryId; }
    public void setFactoryId(Long factoryId) { this.factoryId = factoryId; }
    public String getAgentType() { return agentType; }
    public void setAgentType(String agentType) { this.agentType = agentType; }
    public String getDraftStatus() { return draftStatus; }
    public void setDraftStatus(String draftStatus) { this.draftStatus = draftStatus; }
    public Long getAuditAdminId() { return auditAdminId; }
    public void setAuditAdminId(Long auditAdminId) { this.auditAdminId = auditAdminId; }
    public String getAuditRemark() { return auditRemark; }
    public void setAuditRemark(String auditRemark) { this.auditRemark = auditRemark; }
    public LocalDateTime getAuditTime() { return auditTime; }
    public void setAuditTime(LocalDateTime auditTime) { this.auditTime = auditTime; }
    public Long getCreatedBy() { return createdBy; }
    public void setCreatedBy(Long createdBy) { this.createdBy = createdBy; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
    public LocalDateTime getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(LocalDateTime updatedAt) { this.updatedAt = updatedAt; }
    public String getCustomerName() { return customerName; }
    public void setCustomerName(String customerName) { this.customerName = customerName; }
    public String getCustomerPhone() { return customerPhone; }
    public void setCustomerPhone(String customerPhone) { this.customerPhone = customerPhone; }
    public String getCustomerPhoto() { return customerPhoto; }
    public void setCustomerPhoto(String customerPhoto) { this.customerPhoto = customerPhoto; }
    public String getPrescription() { return prescription; }
    public void setPrescription(String prescription) { this.prescription = prescription; }
    public String getPrescriptionImage() { return prescriptionImage; }
    public void setPrescriptionImage(String prescriptionImage) { this.prescriptionImage = prescriptionImage; }
    public Long getFrameId() { return frameId; }
    public void setFrameId(Long frameId) { this.frameId = frameId; }
    public String getFrameName() { return frameName; }
    public void setFrameName(String frameName) { this.frameName = frameName; }
    public BigDecimal getFramePrice() { return framePrice; }
    public void setFramePrice(BigDecimal framePrice) { this.framePrice = framePrice; }
    public Long getLensId() { return lensId; }
    public void setLensId(Long lensId) { this.lensId = lensId; }
    public String getLensName() { return lensName; }
    public void setLensName(String lensName) { this.lensName = lensName; }
    public BigDecimal getLensPrice() { return lensPrice; }
    public void setLensPrice(BigDecimal lensPrice) { this.lensPrice = lensPrice; }
    public BigDecimal getProcessingFee() { return processingFee; }
    public void setProcessingFee(BigDecimal processingFee) { this.processingFee = processingFee; }
    public BigDecimal getDiscountAmount() { return discountAmount; }
    public void setDiscountAmount(BigDecimal discountAmount) { this.discountAmount = discountAmount; }
    public String getDiscountReason() { return discountReason; }
    public void setDiscountReason(String discountReason) { this.discountReason = discountReason; }
    public BigDecimal getTotalAmount() { return totalAmount; }
    public void setTotalAmount(BigDecimal totalAmount) { this.totalAmount = totalAmount; }
    public Long getGuideId() { return guideId; }
    public void setGuideId(Long guideId) { this.guideId = guideId; }
    public String getGuideName() { return guideName; }
    public void setGuideName(String guideName) { this.guideName = guideName; }
    public String getRecommendReason() { return recommendReason; }
    public void setRecommendReason(String recommendReason) { this.recommendReason = recommendReason; }
    public Long getFormalOrderId() { return formalOrderId; }
    public void setFormalOrderId(Long formalOrderId) { this.formalOrderId = formalOrderId; }
    public String getPayQrCode() { return payQrCode; }
    public void setPayQrCode(String payQrCode) { this.payQrCode = payQrCode; }
}
