package com.lenscabin.common.entity;

import jakarta.persistence.*;
import lombok.Data;
import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 商家统一商品（方案A：单表 + type 字段区分商品类别）
 * 类型: FRAME(镜架) LENS(镜片) SUNGLASSES(墨镜) KIDS(儿童镜) SPORTS(运动镜) READING(老花镜) OTHER(其他)
 *      FINISHED(成品) PACKAGE(套餐)
 */
@Data
@Entity
@Table(name = "lc_merchant_product")
public class MerchantProduct {

    /** 商品类型常量 */
    public static final String TYPE_FRAME = "FRAME";           // 镜架
    public static final String TYPE_LENS = "LENS";             // 镜片
    public static final String TYPE_SUNGLASSES = "SUNGLASSES"; // 墨镜/太阳镜
    public static final String TYPE_KIDS = "KIDS";             // 儿童镜
    public static final String TYPE_SPORTS = "SPORTS";         // 运动镜
    public static final String TYPE_READING = "READING";       // 老花镜
    public static final String TYPE_OTHER = "OTHER";           // 其他
    /** 成品：已装配好、可直接交付的整副眼镜（2026-12-30 用户要求商品列表区分四类） */
    public static final String TYPE_FINISHED = "FINISHED";     // 成品
    /** 套餐：包含镜架 + 镜片的组合商品，组成存 packageItemsJson（2026-12-30） */
    public static final String TYPE_PACKAGE = "PACKAGE";       // 套餐

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** 所属商家 */
    @Column(nullable = false)
    private Long factoryId;

    /** 商品类型: FRAME/LENS/SUNGLASSES/KIDS/SPORTS/READING/OTHER/FINISHED/PACKAGE */
    @Column(nullable = false, length = 20)
    private String type = TYPE_FRAME;

    @Column(nullable = false, length = 200)
    private String name;

    @Column(length = 100)
    private String brand;

    /** 供货价(商家给门店) */
    @Column(precision = 10, scale = 2)
    private BigDecimal supplyPrice;

    /** 建议零售价 */
    @Column(precision = 10, scale = 2)
    private BigDecimal retailPrice;

    /** 商家总仓库存 */
    private Integer stock = 0;

    @Column(length = 20)
    private String status = "ACTIVE";  // ACTIVE / INACTIVE

    @Column(columnDefinition = "TEXT")
    private String description;

    /** 类型特有属性 JSON: {"material":"TR90","color":"黑","shape":"圆","refractiveIndex":"1.60","features":"防蓝光"} */
    @Column(columnDefinition = "TEXT")
    private String specJson;

    @Column(length = 500)
    private String mainImage;

    @Column(length = 2000)
    private String images;

    // ===== MERCH-PRODUCT-TIG-001: tigshop 参考补全字段 =====
    private String productNo;           // 货号/编码
    private BigDecimal marketPrice;     // 市场价
    private BigDecimal costPrice;       // 成本价
    private Long categoryId;            // 分类ID
    private String unit;                // 单位(副/瓶/盒)
    private BigDecimal weight = BigDecimal.ZERO; // 重量(kg)
    private Integer sortOrder = 0;      // 排序(小在前)
    private Integer isHot = 0;          // 热销 1=是
    private Integer isNew = 0;          // 新品 1=是
    private Integer isRecommend = 0;    // 推荐 1=是
    private String video;               // 视频URL
    private String seoKeywords;         // SEO关键词
    private String barcode;             // 条码

    private LocalDateTime createdAt = LocalDateTime.now();
    private LocalDateTime updatedAt = LocalDateTime.now();

    // ===== 二级库 + 眼镜行业扩展字段 =====
    @Column(length = 50)
    private String productCode;     // 商品编码
    @Column(length = 100)
    private String supplier;        // 默认供应商
    private Integer safetyStock = 10;  // 安全库存
    @Column(length = 20)
    private String productCategory;  // 镜框 / 镜片 / 成镜 / 护理 / 服务
    @Column(length = 50)
    private String material;  // 材质（钛合金/TR90/板材/金属）
    @Column(length = 20)
    private String lensRefractiveIndex;  // 折射率
    @Column(length = 100)
    private String lensFunction;    // 功能类型
    @Column(length = 100)
    private String degreeRange;     // 度数范围
    // 门店二级库聚合（由 StoreProduct 汇总）
    @Column(length = 20)
    private String goodsScope = "both";  // shop_only / mall_only / both

    private Boolean needProcessing = true;  // 是否需要加工
    private Boolean notDiscountable = false;  // 是否限制打折（不参与折扣）
    /** 定制眼镜：下单后按各门店顾客订单逐单生产，订单会打上 isCustomOrder 标记并进入生产过程。 */
    private Boolean isCustom = false;

    // 2026-12-21：新增商品工作台 v3 已有录入项，此前无库列（保存即丢）→ 补齐字段落地
    private Boolean isLimitBuy = false;             // 是否限购
    private Integer limitNum;                       // 限购数量（每人累计）
    private Boolean supportExpress = true;          // 支持快递发货
    private Boolean supportPickup = true;           // 支持到店自提
    private Boolean supportLocalDelivery = false;   // 支持同城配送
    @Column(length = 20)
    private String expressType = "fixed";           // 快递计费：fixed 固定运费 / template 运费模板
    @Column(precision = 10, scale = 2)
    private BigDecimal fixedFreight;                // 固定运费（元/单）
    @Column(columnDefinition = "TEXT")
    private String detailContent;                   // 图文详情（HTML）
    @Column(length = 500)
    private String serviceTags;                     // 服务标签，逗号分隔
    private Integer virtualSales = 0;               // 前台展示销量（虚拟）

    // ===== 2026-12-30（LC-PROD-KIND-1230）：商品四类区分 + 自定义商品闭环 =====
    /**
     * 套餐组成（仅 type=PACKAGE 时有意义）。
     * JSON 数组：[{"productId":1,"name":"镜架名","type":"FRAME","qty":1}, ...]
     * 套餐语义恒为「镜架 + 镜片各若干件」，开单时展开成明细行、库存按组成逐件扣减。
     * 非套餐商品恒为 null —— 不用空数组冒充「空套餐」。
     */
    @Column(columnDefinition = "TEXT")
    private String packageItemsJson;

    /**
     * 商品信息待补全（2026-12-30）。
     * true = 由 AI 开单的「自定义商品」自动建档而来，只知道单据上的名称与单价，
     * 规格/品牌/成本/图片等一律未知，<b>禁止置 status=ACTIVE（商城上架）</b>。
     * 店员在 App 补全信息后置 false，才允许上架。
     * 存量商品默认 false，不受影响。
     */
    @Column(nullable = false)
    private Boolean infoIncomplete = false;

    /** 自定义商品来源单号（AI 开单自动建档时写入，便于回溯是哪张单带进来的） */
    @Column(length = 50)
    private String sourceOrderNo;

    /**
     * 门店新建商品的归属门店 ID（2027-01-01，LC-APP-GOODS-STORE-SCOPE-0101）。
     * <p>{@code NULL} = 商家商品库同步（全部门店可见）；非 NULL = 由该门店通过 App 建档，
     * 只有该门店可见，其它门店的 App 商品页与选品池不得出现。
     * 商家后台商品库仍按 factoryId 看全量，不受此列过滤。</p>
     */
    @Column(name = "source_store_id")
    private Long sourceStoreId;

    @Transient private String categoryName;
    @Transient private Integer storeTotalStock;
    @Transient private Integer storeLockedStock;
    @Transient private Integer storeAvailableStock;

    @PreUpdate
    public void preUpdate() { this.updatedAt = LocalDateTime.now(); }
}
