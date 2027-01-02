package com.lenscabin.common.entity;

import jakarta.persistence.*;
import lombok.Data;
import java.math.BigDecimal;
import java.time.LocalDateTime;

@Data
@Entity
@Table(name = "lc_spectacle_order")
public class SpectacleOrder {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 50, unique = true)
    private String orderNo;

    @Column(nullable = false)
    private Long storeId;

    private Long memberId;

    @Column(length = 50)
    private String consumerName;

    @Column(length = 20)
    private String consumerPhone;

    private Long frameId;
    @Column(length = 100)
    private String frameName;

    private Long lensId;
    @Column(length = 100)
    private String lensName;

    private Long prescriptionId;

    @Column(precision = 10, scale = 2)
    private BigDecimal framePrice;

    @Column(precision = 10, scale = 2)
    private BigDecimal lensPrice;

    @Column(precision = 10, scale = 2)
    private BigDecimal processingFee;

    @Column(precision = 10, scale = 2)
    private BigDecimal totalAmount;

    @Column(length = 20)
    private String status;

    @Column(length = 20)
    private String processMode;

    @Column(length = 20)
    private String deliveryMode;

    @Column(length = 100)
    private String expressCompany;

    @Column(length = 50)
    private String expressNo;

    @Column(length = 200)
    private String receiverName;

    @Column(length = 20)
    private String receiverPhone;

    @Column(length = 300)
    private String receiverAddress;

    @Column(length = 20)
    private String paymentMethod;

    @Column(length = 20)
    private String urgent = "NORMAL";

    @Column(length = 20, unique = true)
    private String pickupCode;

    @Column(length = 50)
    private String pickedUpBy;

    @Column(length = 20)
    private String pickupMethod;

    private Long staffId;
    private String staffName;

    @Column(columnDefinition = "TEXT")
    private String notes;

    private LocalDateTime submittedAt;
    private LocalDateTime arrivedAt;
    private LocalDateTime pickedUpAt;
    private LocalDateTime arriveNotifyAt;
    private LocalDateTime createdAt = LocalDateTime.now();
    private LocalDateTime updatedAt = LocalDateTime.now();

    // ===== Phase 2: 导购订单扩展字段 =====
    @Column(length = 20)
    private String orderSource;

    private Long guideId;

    private Long tryonRecordId;

    @Column(length = 20)
    private String channelType;

    private Long blindBoxId;

    @Column(precision = 10, scale = 2)
    private BigDecimal blindBoxDiscount;

    @Column(precision = 10, scale = 2)
    private BigDecimal actualPayAmount;
    /** 新用户首单优惠金额（首单整单打折，totalAmount 已按折后价写入，微信支付取 totalAmount） */
    private BigDecimal firstOrderDiscount;

    private LocalDateTime payTime;

    @Column(length = 20)
    private String orderType;

    /** 定制订单：下单时命中定制眼镜商品自动打标，商家按门店顾客订单逐单生产，门店可在小程序后台看生产过程。 */
    private Boolean isCustomOrder = false;

    // ===== Phase 3: 眼镜行业订单扩展字段 =====
    @Column(length = 20)
    private String subOrderType;

    @Column(length = 100)
    private String channelName;

    @Column(length = 20)
    private String processingStatus;

    private Integer processingProgress = 0;

    @Column(length = 100)
    private String processingNode;

    @Column(length = 50)
    private String processorName;

    /**
     * 加工负责人（lc_store_staff.id）。
     * 为什么加工人名字之外还要 ID：加工人工名字段可能重名或带占位符，
     * 统计"某人做了多少副"必须按 ID 聚合。
     * 2026-10-17 新增（配合 migration_store_process_20261017.sql）
     */
    private Long processorStaffId;

    /**
     * 外发加工厂（lc_proc_factory.id）。
     * 门店「派单送厂」时写入，加工厂端登录后按这个字段拉自己名下的单。
     * 为空 = 还没送厂，或走本店自己加工。
     * 2026-12-01 新增
     */
    @Column(name = "proc_factory_id")
    private Long procFactoryId;

    /**
     * 加工人工费（付给本店师傅，按件算）。
     * 注意与 processingFee（加工费）区分：processingFee 是收顾客的钱，
     * processWage 是付给师傅的钱，两者不是一回事。
     * 2026-10-17 新增
     */
    @Column(precision = 10, scale = 2)
    private BigDecimal processWage;

    /**
     * 是否外包。默认 0 = 本店自己加工，这是主路径不是例外。
     * 2026-10-17 新增
     */
    @Column(nullable = false)
    private boolean outsourced = false;

    /**
     * 外包对象（自由文本，刻意不做下拉）。
     * 库里唯一的 lc_factory 记录是「Demo眼镜工厂」演示数据（domain 为 NULL），
     * 放进下拉会让店员把演示数据当成真实合作方选，所以只能手填。
     * 2026-10-17 新增
     */
    @Column(length = 200)
    private String outsourcedTo;

    /** 外包成本（元）。2026-10-17 新增 */
    @Column(precision = 10, scale = 2)
    private BigDecimal outsourceCost;

    /** 外包原因（防乱用外包）。2026-10-17 新增 */
    @Column(length = 200)
    private String outsourceReason;

    /**
     * 加工工位：磨边机编号（工位屏填写）。2026-10-17 新增
     * 之前设计稿上是写死的假数据，现在落库才算真数据。
     */
    @Column(length = 50)
    private String processMachineNo;

    /** 加工工位：中心厚（mm）。2026-10-17 新增 */
    @Column(precision = 6, scale = 2)
    private BigDecimal processCenterThickness;

    /** 加工工位：边缘厚（mm）。2026-10-17 新增 */
    @Column(precision = 6, scale = 2)
    private BigDecimal processEdgeThickness;

    private LocalDateTime processingStartAt;
    private LocalDateTime processingEndAt;

    @Column(precision = 6, scale = 2)
    private BigDecimal leftSph;
    @Column(precision = 6, scale = 2)
    private BigDecimal leftCyl;
    private Integer leftAxis;
    @Column(precision = 6, scale = 2)
    private BigDecimal leftPd;
    @Column(precision = 6, scale = 2)
    private BigDecimal rightSph;
    @Column(precision = 6, scale = 2)
    private BigDecimal rightCyl;
    private Integer rightAxis;
    @Column(precision = 6, scale = 2)
    private BigDecimal rightPd;

    @Column(length = 100)
    private String lensSpecs;

    @Column(length = 100)
    private String lensBrand;

    private LocalDateTime orderDate;

    @Column(length = 500)
    private String shippingAddress;

    @Column(length = 20)
    private String hasPrescriptionService = "NO";

    // ===== Phase 4: 营销订单扩展字段 =====
    @Column(length = 20)
    private String marketingType;         // GROUP_BUY / FLASH_SALE / FISSION / NONE

    @Column(length = 50)
    private String marketingCode;         // 营销活动编号/团号

    private Long marketingId;             // 营销活动ID

    @Column(length = 100)
    private String marketingName;         // 活动名称

    @Column(precision = 10, scale = 2)
    private BigDecimal originalAmount;    // 活动前原价

    @Column(precision = 10, scale = 2)
    private BigDecimal discountAmount;    // 活动优惠金额

    @Column(precision = 5, scale = 2)
    private BigDecimal discountRate;      // 折扣比例（1=100%，0.8=8折）

    @Column(precision = 10, scale = 2)
    private BigDecimal actualAmount;      // 实收金额

    @Column(length = 20)
    private String groupRole;             // OWNER(团长) / MEMBER(团员)

    private Long groupOwnerOrderId;       // 团长订单ID

    private Integer groupRequiredNum;     // 成团所需人数

    private Integer groupCurrentNum;      // 当前成团人数

    @Column(length = 20)
    private String groupStatus;           // PENDING / SUCCESS / FAILED

    @Column(length = 20)
    private String fissionLevel;          // 裂变层级

    private LocalDateTime marketingStartAt; // 活动开始时间
    private LocalDateTime marketingEndAt;   // 活动结束时间

    /** 门店送厂备料实拍照（相对地址 /merchant/ai-files/...，复用已有上传目录与静态放行） */
    @Column(length = 255)
    private String prepPhotoUrl;

    @Transient private String receiveStatus;  // pending/partial/paid/partial_refund/full_refund
    @PreUpdate
    public void preUpdate() { this.updatedAt = LocalDateTime.now(); }
}
