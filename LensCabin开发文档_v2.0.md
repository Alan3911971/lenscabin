# LensCabin 平台完整开发文档

> **版本**: v2.0 | **日期**: 2026-07-30 | **作者**: AI架构组  
> **仓库**: `Z:\workspace-java\lenscabin-platform\` (NAS 192.168.31.228)  
> **生产**: `121.229.160.2` (天翼云)

---

## 一、项目概述

LensCabin（试镜仓）是一个**眼镜电商多租户SaaS平台**，集成了AI试戴、门店管理、商家ERP、SaaS运营后台等完整功能。

### 核心能力
- 🏪 **门店端** (mod-admin:8089) — 门店日常运营：商品、订单、库存、会员、试戴
- 🏭 **商家端** (mod-merchant:8090) — 商家管理：产品、门店、ERP、财务
- 🌐 **消费者前端** (mod-site-frontend:8080) — 用户浏览、下单、试戴
- 🔌 **API层** (mod-site-api:8081) — RESTful API、微信支付、设备通信
- 🤖 **AI试戴** (HuoshanTryonService) — 火山引擎人像分割+虚拟试戴
- 💰 **三级额度体系** — SaaS→商家→门店→消费，完整资金流

### 技术栈
| 层级 | 技术 | 版本 |
|------|------|------|
| 语言 | Java | 17 (Eclipse Temurin) |
| 框架 | Spring Boot | 3.2.5 |
| ORM | Spring Data JPA + Hibernate | 6.4.4 |
| 模板 | Thymeleaf | 3.x |
| 数据库 | MySQL | 8.x |
| 缓存 | H2 (dev) / MySQL (prod) | - |
| AI网关 | OmniRoute | v3.8.46 |
| AI引擎 | 火山引擎 (豆包) | cn-north-1 |
| 构建 | Maven | 3.9.5 |
| 前端 | Bootstrap 5 + jQuery | - |
| 面板 | BaoPanel (宝塔) | - |

---

## 二、系统架构

### 2.1 模块依赖关系

```
┌─────────────────────────────────────────────────────────────┐
│                    lenscabin-platform (root pom)              │
├──────────┬──────────┬──────────┬──────────┬─────────────────┤
│ mod-common│mod-saas- │ mod-admin│mod-site- │ mod-site-       │
│ (共享层)  │ core     │ (门店/   │ api      │ frontend        │
│          │(核心服务)│  SaaS)   │(REST API)│ (消费者前端)     │
│          │          │          │          │                 │
│ Entities │ Services │ Thymeleaf│ JSON API │ Thymeleaf       │
│ Repos    │ Business │ Pages    │ Endpoints│ Pages           │
│ Utils    │ Logic    │          │          │                 │
└──────────┴──────────┴──────────┴──────────┴─────────────────┘
                    ┌──────────┐
                    │mod-      │
                    │merchant  │
                    │(商家端)  │
                    └──────────┘
```

### 2.2 三入口架构 (生产)

```
                    ┌─────────────────┐
                    │   Nginx (80/443) │
                    └────────┬────────┘
                             │
         ┌───────────────────┼───────────────────┐
         │                   │                   │
  saas.lenscabin.com  lenscabin.com         门店绑定域名
  (SaaS独立入口)      (商家+门店共用)       (消费者前端)
         │                   │                   │
    ┌────┴────┐     ┌───────┴───────┐           │
    │ /admin/ │     │ /admin/       │    mod-site-frontend
    │ 全部    │     │ /merchant/    │         :8080
    │ →8089   │     │ /api/         │
    └─────────┘     │ /             │
                    └───────────────┘
                         │
            ┌────────────┼────────────┐
            │            │            │
     /admin/→8089  /merchant/→8090  /api/→8081
     (门店后台)    (商家后台)     (REST API)
```

### 2.3 Nginx 路由规则 (生产)

```nginx
# lenscabin.com
location /admin/    { proxy_pass http://127.0.0.1:8089; }
location /merchant/ { proxy_pass http://127.0.0.1:8090; }
location /api/      { proxy_pass http://127.0.0.1:8081; }
location /          { proxy_pass http://127.0.0.1:8080; }

# saas.lenscabin.com
location / { proxy_pass http://127.0.0.1:8089; }  # 全部走admin
```

### 2.4 角色矩阵

| 角色 | 入口 | 功能范围 |
|------|------|----------|
| SaaS管理员 | saas.lenscabin.com | 全局配置、商家管理、额度分配 |
| 商家(Factory) | lenscabin.com/merchant/ | 产品管理、门店管理、ERP、财务 |
| 门店管理员 | lenscabin.com/admin/ | 商品、订单、库存、会员、试戴 |
| 消费者 | 门店绑定域名 | 浏览、下单、试戴、评价 |
| 设备(Kiosk) | 门店绑定域名/kiosk | AI试戴自助终端 |

---

## 三、模块详细说明

### 3.1 mod-common（共享层）

**路径**: `mod-common/src/main/java/com/lenscabin/common/`

#### 实体类（90+）

| 分类 | 实体 | 对应数据库表 |
|------|------|-------------|
| **用户** | SiteUser, SessionUser, StoreStaff, StoreMember, CustomerProfile | lc_site_user, lc_store_staff, lc_store_member, lc_customer_profile |
| **商品** | Product, Category, Frame, LensProduct, ImageAsset | lc_product, lc_category, lc_frame, lc_lens_product, lc_image_asset |
| **订单** | Order, OrderItem, SpectacleOrder, PurchaseOrder, TransferOrder | lc_order, lc_order_item, lc_spectacle_order, lc_purchase_order, lc_transfer_order |
| **门店** | Store, StoreDecoration, StoreContent, StorePromotion, StoreAppointment | lc_store, lc_store_decoration, lc_store_content, lc_store_promotion, lc_store_appointment |
| **库存** | StoreFrameInventory, StoreInventoryLog, Stocktake | lc_store_frame_inventory, lc_store_inventory_log, lc_stocktake |
| **商家** | Merchant, MerchantBill, MerchantBomItem, MerchantMaterial, MerchantWorkOrder | lc_merchant_*, lc_merchant_wo_process |
| **额度** | WholesaleQuotaTryon, WholesaleQuotaModel, StoreQuotaTryon, StoreQuotaModel, StoreQuotaPricing, StoreQuotaPurchase, QuotaConsumption, QuotaPurchase | lc_wholesale_quota_*, lc_store_quota_*, lc_quota_* |
| **营销** | Coupon, CouponRecord, FlashSale, GroupBuy, GroupBuyOrder, BlindBox, FissionPlan | lc_coupon, lc_flash_sale, lc_group_buy, lc_blind_box, lc_fission_* |
| **支付** | PlatformAccount, SiteBalance, Settlement, Commission, MemberWallet, WalletTransaction, Withdrawal | lc_platform_account, lc_site_balance, lc_settlement, lc_commission, lc_member_wallet, lc_wallet_transaction, lc_withdrawal |
| **AI** | AiCallLog, TryonDevice, TryonRecord, AgentTask, AgentWorkflow, VideoPublishTask, VoiceCallTask | lc_ai_call_log, lc_tryon_*, lc_agent_*, lc_video_publish_task, lc_voice_call_* |
| **社交** | Review, Favorite, SocialComment, SocialLike, ContentItem | lc_review, lc_favorite, lc_social_*, lc_content_item |
| **系统** | SaasConfig, SysLog, PrintTemplate, ShippingZone, ShopTemplate, Prescription | lc_saas_config, lc_sys_log, lc_print_template, lc_shipping_zone, lc_shop_template, lc_prescription |

#### 工具类
- `SessionUtils` — 门店端Session管理（getStoreId, getFactoryId）
- `MerchantSessionUtils` — 商家端Session管理

#### Repository层
每个Entity对应一个JpaRepository，位于 `common/repository/`

---

### 3.2 mod-saas-core（核心服务层）

**路径**: `mod-saas-core/src/main/java/com/lenscabin/saas/`

#### 服务列表（39个）

| 服务 | 功能 |
|------|------|
| **HuoshanTryonService** | AI试戴核心：调用火山引擎API，含额度检查+扣除 |
| **AiModelService** | AI模型管理 |
| **AiAgentService** | AI代理服务 |
| **FaceAnalyzerService** | 人脸分析 |
| **FrameRecommenderService** | 镜框推荐 |
| **AuthService** | 认证授权 |
| **BalanceService** | 余额管理 |
| **CartService** | 购物车 |
| **PaymentService** | 支付处理 |
| **OrderProcessingService** | 订单处理 |
| **OrderStatisticsService** | 订单统计 |
| **InventoryService** | 库存管理 |
| **StoreFrontService** | 门店前台 |
| **StorePermissionService** | 权限管理 |
| **StorePosService** | POS收银 |
| **SaasConfigService** | SaaS配置 |
| **SiteProductService** | 站点商品 |
| **MerchantBillingService** | 商家计费 |
| **MerchantErpService** | 商家ERP |
| **FinanceService** | 财务管理 |
| **CouponService** | 优惠券 |
| **FlashSaleService** | 限时抢购 |
| **GroupBuyService** | 团购 |
| **BlindBoxService** | 盲盒 |
| **FissionService** | 裂变营销 |
| **MemberWalletService** | 会员钱包 |
| **DashboardService** | 仪表盘 |
| **GuideReportService** | 导购报表 |
| **TryonStatsService** | 试戴统计 |
| **PrintTemplateService** | 打印模板 |
| **EmailMarketingService** | 邮件营销 |
| **MultiPlatformPublisherService** | 多平台发布 |
| **VideoPublishService** | 视频发布 |
| **VoiceCallService** | 语音通话 |
| **VoiceCallTaskService** | 语音任务 |
| **ContentAgentService** | 内容代理 |
| **ErpAiAgentService** | ERP AI代理 |
| **MavisWorkflowService** | 工作流引擎 |
| **SaasApiController** | SaaS API端点 |

#### HuoshanTryonService 核心逻辑

```
请求 → 额度检查(StoreQuotaTryon) → 余额不足则拒绝
     → 调用火山引擎 API (segment + tryon)
     → 扣除额度 → 写入 QuotaConsumption 记录
     → 返回试戴结果
```

配置优先级：环境变量 > application.yml > 数据库

---

### 3.3 mod-admin（门店后台 + SaaS管理）

**路径**: `mod-admin/src/main/java/com/lenscabin/admin/controller/`  
**端口**: 8089  
**Controller数量**: 51个

#### Controller列表

| Controller | 路径前缀 | 功能 |
|-----------|---------|------|
| **AdminHomeController** | /admin/home | 首页仪表盘 |
| **AdminProductController** | /admin/product | 商品管理 |
| **AdminCategoryController** | /admin/category | 分类管理 |
| **AdminOrderController** | /admin/order | 订单管理 |
| **AdminUserController** | /admin/user | 用户管理 |
| **AdminSiteController** | /admin/site | 站点配置 |
| **AdminWechatController** | /admin/wechat | 微信配置 |
| **AdminBalanceController** | /admin/balance | 余额管理 |
| **AdminBillingController** | /admin/billing | 计费管理 |
| **AdminPublishController** | /admin/publish | 发布管理 |
| **AdminReviewController** | /admin/review | 评价管理 |
| **SaasAdminController** | /admin/saas | SaaS管理 |
| **SaasConfigController** | /admin/saas/config | SaaS配置 |
| **SaasQuotaController** | /admin/saas/quota | SaaS额度管理 |
| **StoreQuotaController** | /admin/store/quota | 门店额度自助 |
| **StoreInventoryController** | /admin/store/inventory | 库存管理 |
| **StoreAppointmentController** | /admin/store/appointment | 预约管理 |
| **StoreContentController** | /admin/store/content | 内容管理 |
| **StoreCustomerController** | /admin/store/customer | 客户管理 |
| **StoreDecorationController** | /admin/store/decoration | 店铺装修 |
| **StoreGuideController** | /admin/store/guide | 导购管理 |
| **StoreGuideOrderController** | /admin/store/guide/order | 导购订单 |
| **StoreGuideReportController** | /admin/store/guide/report | 导购报表 |
| **StorePermissionController** | /admin/store/permission | 权限管理 |
| **StorePickupController** | /admin/store/pickup | 取货管理 |
| **StorePosController** | /admin/store/pos | POS收银 |
| **StorePrescriptionController** | /admin/store/prescription | 处方管理 |
| **StorePromotionController** | /admin/store/promotion | 促销管理 |
| **StoreReportController** | /admin/store/report | 报表统计 |
| **StoreServiceController** | /admin/store/service | 售后服务 |
| **StoreStaffController** | /admin/store/staff | 员工管理 |
| **StoreWechatController** | /admin/store/wechat | 门店微信 |
| **TryonDeviceController** | /admin/tryon/device | 试戴设备管理 |
| **AgentController** | /admin/agent | AI代理管理 |
| **BlindBoxController** | /admin/blind-box | 盲盒管理 |
| **CouponController** | /admin/coupon | 优惠券管理 |
| **FinanceController** | /admin/finance | 财务管理 |
| **FissionController** | /admin/fission | 裂变营销 |
| **FlashSaleController** | /admin/flash-sale | 限时抢购 |
| **GroupBuyController** | /admin/group-buy | 团购管理 |
| **MemberWalletController** | /admin/member/wallet | 会员钱包 |
| **OrderFulfillmentController** | /admin/order/fulfillment | 订单履约 |
| **PrintTemplateController** | /admin/print | 打印模板 |
| **ShippingController** | /admin/shipping | 物流管理 |
| **ShopDesignController** | /admin/shop/design | 店铺设计 |
| **MavisOfficeController** | /admin/mavis | Mavis办公 |
| **VoiceAdminController** | /admin/voice | 语音管理 |

---

### 3.4 mod-merchant（商家后台）

**路径**: `mod-merchant/src/main/java/com/lenscabin/merchant/controller/`  
**端口**: 8090  
**Controller数量**: 7个

| Controller | 路径前缀 | 功能 |
|-----------|---------|------|
| **MerchantAuthController** | /merchant/auth | 登录认证 |
| **MerchantHomeController** | /merchant/home | 首页 |
| **MerchantProductController** | /merchant/product | 产品管理 |
| **MerchantStoreController** | /merchant/store | 门店管理(含门店充值) |
| **MerchantOrderController** | /merchant/order | 订单管理 |
| **MerchantQuotaController** | /merchant/quota | 额度管理(定价+购买记录) |
| **MerchantErpController** | /merchant/erp | ERP管理 |

---

### 3.5 mod-site-api（REST API层）

**路径**: `mod-site-api/src/main/java/com/lenscabin/api/controller/`  
**端口**: 8081  
**Controller数量**: 10个

| Controller | 功能 |
|-----------|------|
| **SiteApiController** | 通用API |
| **ApiAuthController** | 用户认证API |
| **ApiCartController** | 购物车API |
| **ApiOrderController** | 订单API |
| **ApiAddressController** | 地址API |
| **ApiReviewController** | 评价API |
| **ApiWechatController** | 微信API |
| **PaymentNotifyController** | 支付回调 |
| **TryonDeviceApiController** | 试戴设备API |
| **SaasApiController** | SaaS API |

---

### 3.6 mod-site-frontend（消费者前端）

**路径**: `mod-site-frontend/src/main/java/com/lenscabin/site/controller/`  
**端口**: 8080  
**Controller数量**: 12个

| Controller | 功能 |
|-----------|------|
| **HomeController** | 首页 |
| **AuthController** | 登录注册 |
| **CartController** | 购物车 |
| **OrderController** | 订单 |
| **AddressController** | 地址 |
| **FavoriteController** | 收藏 |
| **ReviewController** | 评价 |
| **TryonController** | AI试戴 |
| **KioskController** | 自助终端 |
| **FileUploadController** | 文件上传 |
| **SocialFeedController** | 社交动态 |
| **StoreContentController** | 门店内容 |

---

## 四、数据库设计

### 4.1 数据库信息
- **数据库名**: `lenscabin_com`
- **字符集**: UTF-8
- **表数量**: 90张
- **表前缀**: `lc_`

### 4.2 核心表结构

#### 用户体系
```sql
lc_site_user        -- 站点用户（消费者）
lc_store_staff      -- 门店员工
lc_store_member     -- 门店会员
lc_customer_profile -- 客户档案
lc_guide_profile    -- 导购档案
```

#### 商品体系
```sql
lc_product          -- 商品（主表）
lc_category         -- 分类
lc_frame            -- 镜框
lc_lens_product     -- 镜片
lc_image_asset      -- 图片资源
```

#### 订单体系
```sql
lc_order            -- 订单主表
lc_order_item       -- 订单明细
lc_spectacle_order  -- 配镜订单
lc_purchase_order   -- 采购单
lc_transfer_order   -- 调拨单
```

#### 门店体系
```sql
lc_store            -- 门店
lc_store_appointment    -- 预约
lc_store_content        -- 内容
lc_store_decoration     -- 装修
lc_store_followup       -- 跟进
lc_store_frame_inventory -- 镜框库存
lc_store_inventory_log   -- 库存日志
lc_store_member          -- 会员
lc_store_notification    -- 通知
lc_store_online_shop     -- 线上店铺
lc_store_promotion       -- 促销
lc_store_refund          -- 退款
lc_store_repair          -- 维修
lc_store_role_permission -- 角色权限
lc_store_shift           -- 排班
lc_store_staff           -- 员工
lc_store_wechat_config   -- 微信配置
```

#### 商家体系
```sql
lc_merchant_bill         -- 商家账单
lc_merchant_bom_item     -- BOM物料
lc_merchant_customer     -- 商家客户
lc_merchant_inv_op       -- 库存操作
lc_merchant_invoice      -- 发票
lc_merchant_material     -- 物料
lc_merchant_material_tx  -- 物料交易
lc_merchant_piece_wage   -- 计件工资
lc_merchant_qc           -- 质检
lc_merchant_sales_order  -- 销售订单
lc_merchant_wo_process   -- 工单工序
lc_merchant_work_order   -- 工单
```

#### 额度体系（核心）
```sql
-- 第一层：SaaS → 商家
lc_wholesale_quota_tryon  -- 商家试戴额度余额
lc_wholesale_quota_model  -- 商家模型额度余额

-- 第二层：商家 → 门店
lc_store_quota_tryon      -- 门店试戴额度余额
lc_store_quota_model      -- 门店模型额度余额
lc_store_quota_pricing    -- 商家定价（NEW）
lc_store_quota_purchase   -- 门店购买记录（NEW）

-- 消费记录
lc_quota_consumption      -- 额度消耗记录
lc_quota_purchase         -- SaaS购买记录
```

#### 营销体系
```sql
lc_coupon            -- 优惠券
lc_coupon_record     -- 优惠券使用记录
lc_flash_sale        -- 限时抢购
lc_group_buy         -- 团购
lc_group_buy_order   -- 团购订单
lc_blind_box         -- 盲盒
lc_blind_box_prize   -- 盲盒奖品
lc_blind_box_record  -- 盲盒记录
lc_fission_plan      -- 裂变计划
lc_fission_relation  -- 裂变关系
lc_fission_reward    -- 裂变奖励
```

#### 支付体系
```sql
lc_platform_account  -- 平台账户
lc_site_balance      -- 站点余额
lc_settlement        -- 结算
lc_commission        -- 佣金
lc_member_wallet     -- 会员钱包
lc_wallet_transaction -- 钱包交易
lc_withdrawal        -- 提现
```

#### AI体系
```sql
lc_ai_call_log       -- AI调用日志
lc_tryon_device      -- 试戴设备
lc_tryon_record      -- 试戴记录
lc_agent_task        -- AI代理任务
lc_agent_workflow    -- AI工作流
lc_video_publish_task -- 视频发布任务
lc_voice_call_task   -- 语音通话任务
lc_voice_call_blacklist -- 语音黑名单
```

#### 系统表
```sql
lc_saas_config       -- SaaS配置（键值对）
lc_sys_log           -- 系统日志
lc_print_template    -- 打印模板
lc_shipping_zone     -- 物流区域
lc_shop_template     -- 店铺模板
lc_prescription      -- 处方
```

---

## 五、三级额度流转体系（核心业务）

### 5.1 架构图

```
┌─────────────────────────────────────────────────────────┐
│                    Level 1: SaaS → 商家                   │
│  SaaS平台向火山引擎采购API额度                             │
│  商家向SaaS充值购买 WholesaleQuota 余额                    │
│  ├─ WholesaleQuotaTryon (试戴额度)                        │
│  └─ WholesaleQuotaModel (模型额度)                        │
└────────────────────────┬────────────────────────────────┘
                         │ 商家分配额度给门店
┌────────────────────────▼────────────────────────────────┐
│                    Level 2: 商家 → 门店                    │
│  商家设定门店额度单价 (StoreQuotaPricing)                   │
│  门店向商家购买额度 (StoreQuotaPurchase)                    │
│  ├─ StoreQuotaTryon (门店试戴余额)                        │
│  ├─ StoreQuotaModel (门店模型余额)                        │
│  ├─ StoreQuotaPricing (定价表)                            │
│  └─ StoreQuotaPurchase (购买记录)                         │
└────────────────────────┬────────────────────────────────┘
                         │ 门店消费额度
┌────────────────────────▼────────────────────────────────┐
│                    Level 3: 门店 → 消费                    │
│  AI试戴/模型调用时自动扣除门店余额                           │
│  HuoshanTryonService 检查余额 → 调API → 扣减               │
│  └─ QuotaConsumption (消耗记录)                           │
└─────────────────────────────────────────────────────────┘
```

### 5.2 关键代码位置

| 功能 | 文件 | 方法 |
|------|------|------|
| SaaS额度管理 | SaasQuotaController | /admin/saas/quota/* |
| 商家额度定价 | MerchantQuotaController | /merchant/quota/store-pricing |
| 商家查看购买 | MerchantQuotaController | /merchant/quota/store-purchases |
| 门店购买额度 | StoreQuotaController | /admin/store/quota/purchase |
| 门店查看余额 | StoreQuotaController | /admin/store/quota |
| 试戴额度扣除 | HuoshanTryonService | tryon() → deductQuota() |
| 门店充值(已有) | MerchantStoreController | storeRecharge() (第127-181行) |

### 5.3 StoreQuotaPricing 实体

```java
@Entity
@Table(name = "lc_store_quota_pricing")
public class StoreQuotaPricing {
    @Id @GeneratedValue Long id;
    Long factoryId;          // 商家ID
    String quotaType;        // tryon / model
    BigDecimal unitPrice;    // 单价
    String description;      // 描述
    LocalDateTime updatedAt;
}
```

### 5.4 StoreQuotaPurchase 实体

```java
@Entity
@Table(name = "lc_store_quota_purchase")
public class StoreQuotaPurchase {
    @Id @GeneratedValue Long id;
    Long factoryId;          // 商家ID
    Long storeId;            // 门店ID
    String quotaType;        // tryon / model
    Integer tryonAmount;     // 试戴次数
    Long modelAmount;        // 模型次数
    BigDecimal unitPrice;    // 单价
    BigDecimal totalAmount;  // 总金额
    String paymentMethod;    // 支付方式
    String paymentProof;     // 支付凭证
    String paymentStatus;    // pending/confirmed/rejected
    LocalDateTime confirmedAt;
    String confirmedBy;
    String remark;
    LocalDateTime createdAt;
}
```

---

## 六、AI试戴系统

### 6.1 技术链路

```
用户上传照片 → HuoshanTryonService → 火山引擎API
                                      ├─ /segment (人像分割)
                                      ├─ /tryon (虚拟试戴)
                                      └─ /model (3D建模)

配置: application-admin-prod.yml
  volcengine:
    access-key: AKLTZj...
    secret-key: TmpjM...
    region: cn-north-1
```

### 6.2 OmniRoute AI网关

- **地址**: http://192.168.31.228:20128/v1
- **版本**: v3.8.46
- **模型**: 42个，priority-fallback阶梯降级
- **提供商**: 16个（火山/OpenAI/Anthropic等）
- **用途**: LLM推理、AI代理、智能推荐

### 6.3 试戴设备(Kiosk)

- **设备管理**: TryonDeviceController → /admin/tryon/device
- **设备API**: TryonDeviceApiController → /api/v1/tryon/device/*
- **159设备**: 192.168.31.159 (Windows Dell, 已清除待重装)

---

## 七、构建与部署

### 7.1 本地开发环境

```bash
# JDK
JAVA_HOME=C:\Program Files\Eclipse Adoptium\jdk-17.0.19.10-hotspot

# Maven
M2_HOME=C:\tools\apache-maven-3.9.5

# 编译命令（必须用cmd.exe）
cmd.exe /c "set JAVA_HOME=C:\Program Files\Eclipse Adoptium\jdk-17.0.19.10-hotspot&& cd /d Z:\workspace-java\lenscabin-platform && C:\tools\apache-maven-3.9.5\bin\mvn.cmd clean package -pl mod-common,mod-saas-core,mod-merchant,mod-admin -am -DskipTests -P prod"

# ⚠️ 注意：-P prod 启用MySQL驱动，开发不加则用H2
```

### 7.2 Maven Profiles

| Profile | 数据库 | 用途 |
|---------|--------|------|
| dev (默认) | H2 in-memory | 本地开发 |
| prod | MySQL | 生产部署 |

### 7.3 生产部署流程

```bash
# 1. SSH到生产服务器
ssh -p 5366 -i prod_key root@121.229.160.2

# 2. 停止服务
kill -9 $(pgrep java)

# 3. 备份旧JAR
cp /opt/lenscabin/mod-admin.jar /opt/lenscabin/mod-admin.jar.bak

# 4. 上传新JAR（从本地）
scp -P 5366 -i prod_key mod-admin-1.0.0-SNAPSHOT.jar root@121.229.160.2:/opt/lenscabin/mod-admin.jar

# 5. 启动服务
cd /opt/lenscabin
nohup java -jar mod-admin.jar \
  --spring.profiles.active=admin-prod \
  --spring.config.additional-location=file:config/application-admin-prod.yml \
  > logs/admin.log 2>&1 &

# 6. 验证
curl -s -o /dev/null -w '%{http_code}' http://localhost:8089/admin/login
```

### 7.4 生产配置文件

```yaml
# /opt/lenscabin/config/application-admin-prod.yml
server:
  address: 127.0.0.1
  port: 8089
spring:
  datasource:
    url: jdbc:mysql://localhost:3306/lenscabin_com?useSSL=false&characterEncoding=UTF-8&serverTimezone=Asia/Shanghai&allowPublicKeyRetrieval=true
    username: lenscabin_com
    password: ${DB_PASSWORD:CHANGE_ME_SEE_SERVER}
    driver-class-name: com.mysql.cj.jdbc.Driver
  jpa:
    hibernate:
      ddl-auto: update
    properties:
      hibernate:
        dialect: org.hibernate.dialect.MySQLDialect
  thymeleaf:
    cache: true
volcengine:
  access-key: AKLTZj...
  secret-key: TmpjM...
  region: cn-north-1
```

### 7.5 服务端口

| 服务 | 端口 | JAR | Profile |
|------|------|-----|---------|
| mod-admin (门店+SaaS) | 8089 | mod-admin.jar | admin-prod |
| mod-merchant (商家) | 8090 | mod-merchant.jar | prod |
| mod-site-frontend (前端) | 8080 | mod-site-frontend.jar | prod |
| mod-site-api (API) | 8081 | mod-site-api.jar | prod |

---

## 八、服务器信息

### 8.1 生产服务器

| 项目 | 值 |
|------|-----|
| IP | 121.229.160.2 |
| SSH端口 | 5366 |
| 密钥 | prod_key (Ed25519) |
| OS | Linux (天翼云) |
| JDK | OpenJDK 17.0.18 |
| 面板 | BaoPanel (宝塔) |
| Web | Nginx |
| DB | MySQL 8.x |
| 目录 | /opt/lenscabin/ |
| 日志 | /opt/lenscabin/logs/ |

### 8.2 NAS服务器

| 项目 | 值 |
|------|-----|
| IP | 192.168.31.228 |
| 类型 | Synology DSM |
| 用途 | 源码仓库、备份 |
| 路径 | /z/workspace-java/lenscabin-platform/ |
| OmniRoute | :20128 |
| Mock服务 | :8081 |

### 8.3 159设备（待恢复）

| 项目 | 值 |
|------|-----|
| IP | 192.168.31.159 |
| 类型 | Windows Dell |
| 用途 | 试戴机Kiosk |
| 状态 | 已清除，待重装 |
| 目录 | C:\kiosk\ (缺失) |

---

## 九、已知问题与技术债

### 9.1 已修复（2026-07-30）

| 问题 | 修复方式 |
|------|---------|
| AdminHomeController 多余 `}` | Patch删除 |
| SessionUser 缺 setFactoryId() | 添加方法 |
| Order 缺 storeId 字段 | 添加字段+getter/setter |
| OrderRepository 缺 findByStoreId | 添加方法 |
| MySQL驱动未打包 | 加 `-P prod` profile |
| admin-prod.yml 缺 driver-class-name | 添加配置 |
| admin.css 源码仓库为空 | 从生产提取同步 |
| merchant/layout.html 不存在 | 新建 |

### 9.2 待处理

| 问题 | 优先级 | 说明 |
|------|--------|------|
| 159试戴机重装 | P1 | 需从NAS获取源文件 |
| 支付通道配置 | P1 | 微信/支付宝商户号待填 |
| 消费者端部署 | P2 | mod-site-api + mod-site-frontend |
| OmniRoute Memory API | P2 | 401 Unauthorized |
| 8081公网访问 | P2 | ISP/安全组阻断 |
| Session管理优化 | P3 | 当前基于内存，需Redis |

---

## 十、开发规范

### 10.1 代码规范
- Java 17，Spring Boot 3.2.5
- 实体用JPA注解，表名前缀 `lc_`
- Controller返回Thymeleaf模板名或JSON
- Service层处理业务逻辑，Repository层只做数据访问
- 配置走 `application-{profile}.yml`，敏感信息走环境变量

### 10.2 分支策略
- `main` — 生产分支
- 开发在本地，编译通过后直接部署
- 无CI/CD，手动编译+SCP部署

### 10.3 数据库变更
- Hibernate ddl-auto=update 自动迁移
- 新增字段/表会自动创建
- 不会自动删除或修改已有列

### 10.4 部署检查清单
- [ ] 编译时加 `-P prod`
- [ ] 验证JAR包含 `mysql-connector-j`
- [ ] 备份旧JAR
- [ ] 检查端口未被占用
- [ ] 验证HTTP 200
- [ ] 检查日志无ERROR

---

## 十一、项目统计

| 指标 | 数量 |
|------|------|
| Maven模块 | 7个 (含1个归档) |
| Controller | 80个 (活跃) |
| Service | 39个 |
| Entity | 90个 |
| 数据库表 | 90张 |
| 配置项 | 21条 (lc_saas_config) |
| Thymeleaf模板 | 100+ |
| Java源文件 | 300+ |

---

## 十二、快速参考

### 常用命令

```bash
# 编译全部（生产）
cmd.exe /c "set JAVA_HOME=C:\Program Files\Eclipse Adoptium\jdk-17.0.19.10-hotspot&& cd /d Z:\workspace-java\lenscabin-platform && C:\tools\apache-maven-3.9.5\bin\mvn.cmd clean package -DskipTests -P prod"

# 编译指定模块
cmd.exe /c "... mvn.cmd clean package -pl mod-common,mod-saas-core,mod-admin -am -DskipTests -P prod"

# SSH到生产
ssh -p 5366 -i prod_key root@121.229.160.2

# 查看生产日志
ssh ... 'tail -100 /opt/lenscabin/logs/admin.log'

# 检查服务状态
ssh ... 'ss -tlnp | grep -E "8089|8090|8080|8081"'

# 重启服务
ssh ... 'kill -9 $(pgrep java); sleep 2; cd /opt/lenscabin && nohup java -jar mod-admin.jar ... &'
```

### 重要路径

```
源码仓库:   Z:\workspace-java\lenscabin-platform\
生产目录:   /opt/lenscabin/
生产配置:   /opt/lenscabin/config/
生产日志:   /opt/lenscabin/logs/
NAS备份:    /z/workspace-java/lenscabin-platform/
```

---

*文档结束。如有疑问请联系架构组。*
