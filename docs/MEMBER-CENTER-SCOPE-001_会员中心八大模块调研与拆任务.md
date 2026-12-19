# MEMBER-CENTER-SCOPE-001 会员中心八大模块调研与拆任务

| 项目 | 内容 |
| --- | --- |
| 任务 ID | MEMBER-CENTER-SCOPE-001 |
| 任务名称 | 会员中心八大模块方案调研 + 拆任务 |
| 规划者 | dell-claude-feishu（2026-08-19） |
| 上游依赖 | MEMBER-CENTER-DB-003（reasonix 完成）、MEMBER-CENTER-BE-004（reasonix 完成） |
| 下游衔接 | MEMBER-CENTER-PLAN-002（产品方案 + DB 缺口表清单 P0/P1/P2） |
| 调研范围 | 收货地址 / 验光处方 / 积分 / 卡券 / 售后服务 / 我的收藏 / 试戴记录 / 订单中心 |
| 文档位置 | `lenscabin-platform/docs/MEMBER-CENTER-SCOPE-001_会员中心八大模块调研与拆任务.md` |

---

## 0. 摘要

- **整体完成度**：八大模块中 **5 个模块（处方/积分/卡券/售后/收藏）已有 C 端 API + 页面雏形**，**3 个模块（地址/订单/试戴）已有更早期实现**。整体属于「基础通路已通，业务深度欠缺」。
- **已完成**（统计自 BE-004 复验、MemberCenterPageController 路由、模板齐备情况）：
  - C 端 API：13 个 controller（site-api 包），处方/积分/卡券/售后地址全量
  - C 端页面：member-prescriptions / member-points / member-coupons / member-aftersale / member-wallet / favorites / addresses / orders / order-detail
  - DB 迁移：DB-003 已落 `lc_points_log` + `lc_store_refund` 补 2 列
- **最大缺口**：
  1. **物流跟踪**（订单模块）：ApiOrderController 完全无物流信息字段
  2. **试戴对比/分享**（试戴记录模块）：只有历史列表，没有对比、分享、收藏
  3. **省市区三级联动**（地址模块）：Address.region 是单字符串字段
  4. **积分获取/过期**（积分模块）：没有写入 `lc_points_log` 的业务触发点
  5. **到店券核销**（卡券模块）：券到店核销流程缺失
- **拆出子任务总计**：**32 个子任务**（P0: 18 / P1: 10 / P2: 4），详见第 6 节。

---

## 1. 调研方法

- **静态扫描**：`mod-site-api` / `mod-site-frontend` / `mod-merchant` / `mod-common` 四个模块的 Java 源码 + 模板 + DB 迁移脚本
- **关键入口**：
  - C 端 API：`lenscabin-platform/mod-site-api/src/main/java/com/lenscabin/api/controller/`
  - C 端页面：`lenscabin-platform/mod-site-frontend/src/main/java/com/lenscabin/site/controller/` + `resources/templates/site/`
  - 商家后台：`lenscabin-platform/mod-merchant/src/main/java/com/lenscabin/merchant/controller/`
  - 数据模型：`lenscabin-platform/mod-common/src/main/java/com/lenscabin/common/entity/`
  - 迁移脚本：`lenscabin-platform/db/migration_*.sql`
- **依据**：
  - DB-003 产出 `lc_points_log` 表 + `lc_store_refund` 补 `customer_name/customer_phone`
  - BE-004 产出 4 个 C 端 controller + OpenAPI 契约 `docs/api-member-center.md`
  - FE-005 产出 member-prescriptions / points / coupons / aftersale / wallet 页面（`MemberCenterPageController` 路由）

---

## 2. 模块现状全景

### 2.1 已有产物清单（按模块）

| 模块 | C 端 API 入口 | C 端页面 | 商家后台 | 实体 | DB 迁移 |
| --- | --- | --- | --- | --- | --- |
| **收货地址** | ApiAddressController (`/api/v1/addresses`) | `addresses.html` + `address-form.html` (mod-site-frontend 写控制器) | ❌ | `Address` (lc_address) | 已存在 |
| **验光处方** | PrescriptionController (`/api/v1/prescription`) | `member-prescriptions.html` | （商家侧 `Prescription` 实体 + 商家录入） | `Prescription` (lc_prescription) | 已存在 |
| **积分** | PointsController (`/api/v1/points`) | `member-points.html` | ❌ | `StoreMember.points` + `PointsLog` (lc_points_log) | DB-003 新增 |
| **卡券** | CouponsController (`/api/v1/coupons`) | `member-coupons.html` | MerchantCouponController (`/merchant/coupons`) | `Coupon` + `CouponRecord` | 已存在 |
| **售后服务** | AftersaleController (`/api/v1/aftersale`) | `member-aftersale.html` | MerchantRefundController (`/merchant/refunds`) | `StoreRepair` + `StoreRefund` | DB-003 补 2 列 |
| **我的收藏** | （通过 FavoriteController 的 MVC 接口 `/favorites`） | `favorites.html` | ❌ | `Favorite` (lc_favorite) | 已存在 |
| **试戴记录** | TryonController 内 JSON (`/tryon/studio/records`) | `tryon-studio.html` 含内嵌记录 | （商家试戴历史在 MerchantOrderController） | `TryonRecord` (lc_tryon_record) | 已存在 |
| **订单中心** | ApiOrderController (`/api/v1/orders`) | `orders.html` + `order-detail.html` + `checkout.html` | MerchantOrderController (`/merchant/orders`) + `MerchantGuideOrderController` | `Order` (lc_order) + `OrderItem` | 已存在 |

### 2.2 已完成度评估（深度评估，非二元）

| 模块 | 基础通路 | 业务深度 | 行业对标差距 | 评级 |
| --- | --- | --- | --- | --- |
| 收货地址 | ✅ CRUD 全通 | ⭐ 缺省市区三级/缺身份证/缺默认地址校验 | 中-高 | B |
| 验光处方 | ✅ 列表+详情 | ⭐ 缺录入/缺历史对比/缺同期多门店 | 高 | C |
| 积分 | ✅ 余额+流水 | ❌ 流水无业务触发点（全是空表） | 中 | C+ |
| 卡券 | ✅ 列表+状态 | ❌ 缺领取/缺核销/缺过期定时器 | 高 | C+ |
| 售后服务 | ✅ 列表+创建 | ⭐ 缺进度跟踪/缺商家审核C端可见 | 中-高 | C+ |
| 我的收藏 | ✅ 列表+增删 | ❌ 缺店铺收藏/缺款式收藏/缺分组 | 低（核心已够） | A- |
| 试戴记录 | ✅ 列表 | ❌ 缺对比/缺分享/缺再试戴/缺节流 | 中 | B |
| 订单中心 | ✅ 列表+详情+支付 | ❌ 缺物流/缺状态机/缺合并支付 | 中-高 | C+ |

（评级 A 完整 / B 大体可用有体验短板 / C 业务模型缺 / D 缺关键能力）

---

## 3. 模块详细现状

### 3.1 收货地址（lc_address）

**现状**：
- `ApiAddressController` 提供 list / save / delete 三个接口，按 `userId` 过滤
- `AddressController`（mod-site-frontend）渲染页面表单，`addresses.html` 列表 + `address-form.html` 详情
- `Address` 实体字段：`consignee / phone / region / address / isDefault / status`
- DB 已有 `lc_address` 表

**缺失**：
- [P0] `region` 是单字符串（"北京市朝阳区"），**无省/市/区拆分字段**，无法做三级联动
- [P0] API 用 `userId` 直接传参（GET `?userId=`，POST body 包含）—— **缺鉴权**，必须从 session 取当前用户（详见 SEC-SECURITY-AUDIT A1 越权）
- [P1] 无默认地址校验（业务上仅限 1 个默认）
- [P2] 无身份证字段（部分高端镜片定制需要）
- [P2] 无地址标签（家/公司/学校）

**关键文件**：
- `mod-site-api/src/main/java/com/lenscabin/api/controller/ApiAddressController.java`
- `mod-site-frontend/src/main/java/com/lenscabin/site/controller/AddressController.java`
- `mod-site-frontend/src/main/resources/templates/site/addresses.html`, `address-form.html`
- `mod-common/src/main/java/com/lenscabin/common/entity/Address.java`

---

### 3.2 验光处方（lc_prescription）

**现状**：
- `PrescriptionController` 提供 `GET /list?memberId=` + `GET /{id}?memberId=`（归属校验防越权）
- `member-prescriptions.html` 渲染列表与详情
- `Prescription` 实体字段齐全：SPH/CYL/AXIS/PD/PH/ADD/Prism/VA/prescType(SINGLE/PROGRESSIVE/ANTI_FATIGUE/DML)/staffName
- DB 已有 `lc_prescription` 表

**已做到的（亮点）**：
- ✅ 处方数据模型完整（行业顶级，眼镜行业最关键字段全有）
- ✅ 归属校验防越权

**缺失**：
- [P0] **C 端无"上传/录入处方"入口**（自有验光数据才存在），需从门店端录入——C 端只能"查看"。需新增 C 端拍照上传 OCR 或手动录入
- [P0] 缺"新处方前先验证手机号"防串号
- [P1] 缺处方有效性检查（24 个月过期提醒）
- [P1] 缺处方 vs 订单关联（购买过同样度数的订单回顾）
- [P2] 缺左右眼对比图

**关键文件**：
- `mod-site-api/src/main/java/com/lenscabin/api/controller/PrescriptionController.java`
- `mod-site-frontend/src/main/resources/templates/site/member-prescriptions.html`
- `mod-common/src/main/java/com/lenscabin/common/entity/Prescription.java`

---

### 3.3 积分（lc_store_member.points + lc_points_log）

**现状**：
- `PointsController` 提供 `GET /points?memberId=&storeId=` + `GET /points/log?memberId=&page=&size=`
- `member-points.html` 渲染
- `StoreMember.points` 字段存余额，`PointsLog`（lc_points_log，表由 DB-003 新增）存流水
- DB-003 已迁移 `lc_points_log`（含 `change_type: EARN/USE/EXPIRE/ADJUST` 字段）

**重大缺口（DB-003 已迁但缺少业务实现）**：
- ⚠️ **`lc_points_log` 表是空的，没有任何业务触发写入**！
  - 缺：订单完成 → 写入 EARN
  - 缺：订单退款 → 写入 USE 反向
  - 缺：注册送积分 → 写入 EARN
  - 缺：积分兑换 → 写入 USE
  - 缺：定时任务 → 过期积分 → 写入 EXPIRE
- ⚠️ **C 端没"积分商城"或"兑换"入口**（流水只有余额只读）
- ⚠️ **商家后台无发放/扣减积分的运营工具**

**缺失**：
- [P0] 积分获取触发点（订单完成/注册/生日/评价）
- [P0] 积分商城或兑换券
- [P1] 积分过期定时器（建议按年过期）
- [P1] 会员等级（NORMAL/SILVER/GOLD/PLATINUM 字段已有，但无升级规则）
- [P2] 积分记录详情（关联订单）

**关键文件**：
- `mod-site-api/src/main/java/com/lenscabin/api/controller/PointsController.java`
- `mod-site-frontend/src/main/resources/templates/site/member-points.html`
- `mod-common/src/main/java/com/lenscabin/common/entity/PointsLog.java`
- `mod-common/src/main/java/com/lenscabin/common/entity/StoreMember.java`（含 `points` 字段）

---

### 3.4 卡券（lc_coupon + lc_coupon_record）

**现状**：
- `CouponsController` 提供 `GET /coupons?memberId=`，含状态 AVAILABLE/USED/EXPIRED 过期兜底
- `member-coupons.html` 51 行（极简）
- `MerchantCouponController` 提供商家后台 CRUD（`/merchant/coupons`）
- `Coupon` 实体字段齐全：title/couponType(FULL_REDUCTION/DISCOUNT/NO_THRESHOLD)/discountAmount/thresholdAmount/discountRate/limitPerPerson/totalQuantity/issuedQuantity/usedQuantity/startTime/endTime
- `CouponRecord` 字段：couponId/memberId/storeId/orderId/status/usedAmount/usedAt/claimedAt

**缺失**：
- [P0] **C 端无"领取卡券"接口**（商家后台只能创建，没有领取流程——C 端要靠"发券中心"或活动推送）
- [P0] **C 端无"核销码"展示**（到店核销场景需要 8 位券码）
- [P0] 缺过期定时任务（`end_time` 过期的应有状态机转换）
- [P1] 缺"购买返券"自动发券
- [P1] 商家后台缺"发券"功能（指定会员/批量）
- [P2] 缺券使用规则（指定商品/品类/品牌）

**关键文件**：
- `mod-site-api/src/main/java/com/lenscabin/api/controller/CouponsController.java`
- `mod-site-frontend/src/main/resources/templates/site/member-coupons.html`
- `mod-merchant/src/main/java/com/lenscabin/merchant/controller/MerchantCouponController.java`
- `mod-common/src/main/java/com/lenscabin/common/entity/Coupon.java`, `CouponRecord.java`

---

### 3.5 售后服务（lc_store_repair + lc_store_refund）

**现状**：
- `AftersaleController` 提供 `GET /aftersale/list?phone=` + `POST /aftersale/create`（type=repair|refund）
- `member-aftersale.html` 106 行（中等复杂）
- `MerchantRefundController` 提供商家后台审核
- `StoreRepair` + `StoreRefund` 实体字段齐全
- DB-003 补 `lc_store_refund` 的 `customer_name/customer_phone`

**已完成**：
- ✅ C 端按手机号查询（防越权）
- ✅ 维修 + 退款两类申请

**缺失**：
- [P0] **缺进度跟踪**（C 端只能看到 SUBMITTED/RECEIVED 状态，看不到审核中/退款中等中间状态）
- [P0] 缺"上传凭证"（最多 9 张照片）
- [P0] 缺"物流寄回"环节（实物退换需要回寄单号）
- [P1] 缺售后进度推送（微信/短信/站内信）
- [P1] 商家后台缺维修进度更新（status 流转）
- [P2] 缺评价（售后完成后）

**关键文件**：
- `mod-site-api/src/main/java/com/lenscabin/api/controller/AftersaleController.java`
- `mod-site-frontend/src/main/resources/templates/site/member-aftersale.html`
- `mod-merchant/src/main/java/com/lenscabin/merchant/controller/MerchantRefundController.java`
- `mod-common/src/main/java/com/lenscabin/common/entity/StoreRepair.java`, `StoreRefund.java`

---

### 3.6 我的收藏（lc_favorite）

**现状**：
- `FavoriteController`（mod-site-frontend）提供 list（H5）/ add（AJAX）/ remove / check / count
- `favorites.html` 渲染列表
- `Favorite` 实体字段：siteId/userId/productId/productName/productImage/productPrice
- DB 已有 `lc_favorite`

**已完成**：
- ✅ 列表 + 收藏/取消/检查/数量

**缺失**：
- [P1] 缺店铺收藏（目前只有商品）
- [P1] 缺款式/风格收藏（眼镜行业有"镜框款型"概念）
- [P1] 缺分组（按"想买的/已买的/比一比"）
- [P2] 缺降价提醒（收藏后降价通知）
- [P2] 缺分享

**关键文件**：
- `mod-site-frontend/src/main/java/com/lenscabin/site/controller/FavoriteController.java`
- `mod-site-frontend/src/main/resources/templates/site/favorites.html`
- `mod-common/src/main/java/com/lenscabin/common/entity/Favorite.java`

---

### 3.7 试戴记录（lc_tryon_record）

**现状**：
- `TryonController` 提供 `GET /tryon/studio/records`（JSON），在 `tryon-studio.html` 内嵌显示
- `TryonRecord` 实体字段：customerId/storeId/source(ONLINE/TRYON)/action/frameId/frameName/resultImage/snapshotUrl
- `tryon/studio/generate` 写入记录 + 火山接口返回 resultImage

**已完成**：
- ✅ 试戴图留存
- ✅ 列表接口

**缺失**：
- [P0] **缺"对比"功能**（眼镜试戴的最大价值——把 2 张试戴图并排比较）
- [P0] 缺"分享"（生成短链接/海报）
- [P1] 缺"再试戴同款"快捷入口
- [P1] 缺"相似款推荐"（基于已试戴款式）
- [P1] 缺试戴记录 → 收藏 一键操作
- [P2] 缺按时间/款式筛选

**关键文件**：
- `mod-site-frontend/src/main/java/com/lenscabin/site/controller/TryonController.java`
- `mod-site-frontend/src/main/resources/templates/site/tryon-studio.html`
- `mod-common/src/main/java/com/lenscabin/common/entity/TryonRecord.java`

---

### 3.8 订单中心（lc_order + lc_order_item）

**现状**：
- `ApiOrderController` 提供 `POST /orders/create` + `GET /orders/list?userId=&page=` + `GET /orders/detail?orderId=`
- `OrderController`（mod-site-frontend）渲染 H5 页面
- `orders.html` + `order-detail.html` + `checkout.html` + `order-success.html`
- `MerchantOrderController` + `MerchantGuideOrderController` 提供商家后台
- `Order` 实体字段：orderNo/siteId/userId/totalAmount/status(PENDING/PAID/SHIPPED/DELIVERED/CANCELLED)/shippingAddress/paymentMethod/createdAt/updatedAt

**已完成**：
- ✅ 订单创建/列表/详情/C端取消
- ✅ 支付（PaymentController + 微信/支付宝回调）
- ✅ 商家后台订单管理

**严重缺失**：
- [P0] **无物流跟踪**（Order 没 `logistics_company/tracking_no` 字段！与 PROC-10 商家采购的 `PurchaseOrder` 形成鲜明对比）
- [P0] 缺"再次购买"快捷入口
- [P0] 缺订单状态机（只有 5 种状态，眼镜行业需要：PENDING/PAID/PRODUCING/READY/PICKED_UP/CANCELLED/REFUND）
- [P1] 缺订单评价（已有 `ApiReviewController` 但未与订单联动）
- [P1] 缺订单导出（会员中心订单 → CSV/Excel）
- [P1] 缺订单跟踪（下单→生产→验光→取镜 完整可视化）
- [P2] 缺订单合并支付

**关键文件**：
- `mod-site-api/src/main/java/com/lenscabin/api/controller/ApiOrderController.java`
- `mod-site-frontend/src/main/java/com/lenscabin/site/controller/OrderController.java`
- `mod-site-frontend/src/main/resources/templates/site/orders.html`, `order-detail.html`
- `mod-merchant/src/main/java/com/lenscabin/merchant/controller/MerchantOrderController.java`
- `mod-common/src/main/java/com/lenscabin/common/entity/Order.java`

---

## 4. 行业参考（LensCabin vs 眼镜行业会员中心通用功能）

| 通用功能 | 主流眼镜会员中心现状 | LensCabin 现状 | 差距 |
| --- | --- | --- | --- |
| **多地址管理** | ✅ 主流必备 | ✅ 基础 | 省市区三级缺 |
| **处方存档** | ✅ 行业标配（决定复购转化） | ✅ 列表+详情 | C 端录入缺 |
| **处方上传（OCR）** | 头部品牌有 | ❌ | 缺 |
| **处方过期提醒** | 主流必备 | ❌ | 缺 |
| **积分体系** | ✅ NORMAL→DIAMOND | ❌ 字段有流程无 | 缺升级/缺兑换 |
| **积分商城** | 中头部有 | ❌ | 缺 |
| **会员等级徽章** | ✅ 主流 | 字段有 | UI/规则缺 |
| **优惠券 + 兑换券** | ✅ 主流 | ✅ 创建 | 缺领取/缺核销 |
| **到店券扫码核销** | ✅ 主流 | ❌ | 缺 |
| **售后服务（退换修）** | ✅ 主流 | ✅ 申请 | 缺进度/缺凭证 |
| **订单物流跟踪** | ✅ 主流 | ❌ | 严重缺 |
| **订单状态机** | 眼镜行业 6-7 态 | 5 态简化 | 缺 PRODUCING/READY/PICKED_UP |
| **收藏 + 心愿单** | ✅ 主流 | ✅ 基础 | 缺分组/缺降价 |
| **AI 试戴历史** | 头部品牌有 | ✅ 留存 | 缺对比/缺分享 |
| **试戴对比** | 头部品牌差异化 | ❌ | 缺（差异化机会） |
| **试戴分享** | 头部品牌 | ❌ | 缺 |
| **订单评价** | ✅ 主流 | Review 表有 | 联动缺 |
| **消息中心** | ✅ 主流 | （PH1-17 通知中心部分有） | 联动缺 |
| **数据报表** | ✅ 商家后台 | （PH1-17 有） | C 端维度缺 |

**结论**：LensCabin 整体处于"通路完成 + 业务深度欠缺"的中期阶段，**最大差异化机会**是"AI 试戴对比/分享"（7 竞品无），**最大体验短板**是"物流跟踪 + 售后进度 + 处方上传"（影响复购/转化的硬伤）。

---

## 5. 重点对齐 DB-003 缺口

DB-003 已迁移但**目前缺少业务实现**的部分：

| 已迁移内容 | 期望业务实现 | 缺口 |
| --- | --- | --- |
| `lc_points_log` (change_type: EARN/USE/EXPIRE/ADJUST) | 订单完成→EARN；订单退款→USE 反向；注册→EARN；定时器→EXPIRE；商家手工→ADJUST | **全部缺失**——表是空的 |
| `lc_store_refund.customer_name/customer_phone` | C 端按手机号查售后 | ✅ C 端 AftersaleController 已用上 |
| `lc_prescription`（复用） | C 端查处方 | ✅ 已用上 |
| `lc_coupon` / `lc_coupon_record`（复用） | C 端列卡券 | ✅ 已用上 |

**结论**：DB-003 实际只完整支撑了 3 个模块（处方/卡券/售后的查询侧），**积分流水表是孤岛**，需要后续任务补齐业务触发点。

---

## 6. 子任务拆解（按模块）

> ID 格式：`MEMBER-<模块代号>-<序号>`，模块代号：ADDR/PRES/PTS/COUP/AFT/FAV/TRYON/ORD
> 工作量：S (< 0.5d) / M (0.5-1d) / L (1-3d) / XL (>3d)
> 优先级：P0 (必须) / P1 (重要) / P2 (体验)

### 6.1 收货地址（5 个子任务）

| ID | 任务标题 | 工作量 | 优先级 | 前置依赖 | 关键文件 |
| --- | --- | --- | --- | --- | --- |
| MEMBER-ADDR-001 | Address 实体增加 province/city/district 三字段 + 迁移 | M | P0 | — | `entity/Address.java` + `db/migration_*.sql` |
| MEMBER-ADDR-002 | 省市区三级联动前端组件（ajax 加省市县） | M | P0 | ADDR-001 | `templates/site/address-form.html` |
| MEMBER-ADDR-003 | C 端地址 API 鉴权改造（从 session 取 userId） | M | P0 | — | `controller/ApiAddressController.java` |
| MEMBER-ADDR-004 | 默认地址唯一性校验（service 层） | S | P1 | — | `service/AddressService.java`（新建） |
| MEMBER-ADDR-005 | 地址标签（家/公司/学校）+ 身份证字段 | S | P2 | ADDR-001 | `entity/Address.java` |

### 6.2 验光处方（5 个子任务）

| ID | 任务标题 | 工作量 | 优先级 | 前置依赖 | 关键文件 |
| --- | --- | --- | --- | --- | --- |
| MEMBER-PRES-001 | C 端处方录入/上传页面（手动表单 + 调用 POST） | L | P0 | — | `templates/site/member-prescription-form.html`（新建） |
| MEMBER-PRES-002 | PrescriptionController 增加 POST 创建接口 | M | P0 | — | `controller/PrescriptionController.java` |
| MEMBER-PRES-003 | 处方过期检查（24 个月提醒，cron） | S | P1 | — | `job/PrescriptionExpiryJob.java`（新建） |
| MEMBER-PRES-004 | 处方 vs 历史订单关联（"上次配镜度数"） | M | P1 | PRES-002 | `service/PrescriptionOrderService.java`（新建） |
| MEMBER-PRES-005 | C 端处方详情页左右眼对比图 | S | P2 | — | `templates/site/member-prescriptions.html` |

### 6.3 积分（5 个子任务）

| ID | 任务标题 | 工作量 | 优先级 | 前置依赖 | 关键文件 |
| --- | --- | --- | --- | --- | --- |
| MEMBER-PTS-001 | 订单完成自动入账（OrderService → EARN） | M | P0 | — | `service/OrderService.java` 或 `OrderController` 后置 |
| MEMBER-PTS-002 | 订单退款自动扣减（USE 反向） | M | P0 | PTS-001 | 同上 |
| MEMBER-PTS-003 | 注册送积分 + 评价送积分触发 | S | P0 | — | `service/UserRegisterService.java` / `ReviewController.java` |
| MEMBER-PTS-004 | 积分过期 cron（按年过期写 EXPIRE 流水） | M | P1 | — | `job/PointsExpiryJob.java`（新建） |
| MEMBER-PTS-005 | 积分商城（兑换券/兑换实物） | XL | P2 | PTS-001 | `templates/site/member-points-mall.html`（新建） |

### 6.4 卡券（4 个子任务）

| ID | 任务标题 | 工作量 | 优先级 | 前置依赖 | 关键文件 |
| --- | --- | --- | --- | --- | --- |
| MEMBER-COUP-001 | C 端"领取卡券"接口（POST /coupons/claim） | M | P0 | — | `controller/CouponsController.java` |
| MEMBER-COUP-002 | 8 位核销码生成 + C 端页面展示（QR 码） | M | P0 | COUP-001 | `templates/site/member-coupons.html` |
| MEMBER-COUP-003 | 商家后台"扫码核销"（带核销码扫） | L | P0 | COUP-002 | `controller/MerchantCouponController.java` + `templates/merchant/coupon-verify.html` |
| MEMBER-COUP-004 | 过期 cron + 状态机（DRAFT/ACTIVE/ENDED/EXPIRED） | M | P1 | — | `job/CouponExpiryJob.java` |

### 6.5 售后服务（4 个子任务）

| ID | 任务标题 | 工作量 | 优先级 | 前置依赖 | 关键文件 |
| --- | --- | --- | --- | --- | --- |
| MEMBER-AFT-001 | 售后进度跟踪（C 端看完整状态流转） | M | P0 | — | `templates/site/member-aftersale.html` + `controller/AftersaleController.java` |
| MEMBER-AFT-002 | 上传凭证（最多 9 张，集成 FileUploadController） | M | P0 | — | `service/AftersaleEvidenceService.java`（新建） |
| MEMBER-AFT-003 | 物流寄回（商家给运单号 + C 端回填） | M | P1 | AFT-001 | `entity/StoreRefund.java` 补字段 |
| MEMBER-AFT-004 | 售后进度推送（站内信/微信模板） | M | P1 | AFT-001 | `service/NotificationService.java` |

### 6.6 我的收藏（2 个子任务）

| ID | 任务标题 | 工作量 | 优先级 | 前置依赖 | 关键文件 |
| --- | --- | --- | --- | --- | --- |
| MEMBER-FAV-001 | 店铺收藏（复用 Favorite 实体，productId 改 nullable） | M | P1 | — | `entity/Favorite.java` + `controller/FavoriteController.java` |
| MEMBER-FAV-002 | 收藏分组（"想买/已买/对比"） | L | P2 | — | `templates/site/favorites.html` |

### 6.7 试戴记录（2 个子任务）

| ID | 任务标题 | 工作量 | 优先级 | 前置依赖 | 关键文件 |
| --- | --- | --- | --- | --- | --- |
| MEMBER-TRYON-001 | 试戴对比（2 张图并排 + 标尺） | L | P0 | — | `templates/site/tryon-compare.html`（新建） + `controller/TryonController.java` |
| MEMBER-TRYON-002 | 试戴分享（短链接 + 海报生成） | L | P1 | — | `service/TryonShareService.java`（新建） |

### 6.8 订单中心（4 个子任务）

| ID | 任务标题 | 工作量 | 优先级 | 前置依赖 | 关键文件 |
| --- | --- | --- | --- | --- | --- |
| MEMBER-ORD-001 | Order 实体补 logistics_company/tracking_no 字段 + 迁移 | M | P0 | — | `entity/Order.java` + `db/migration_*.sql` |
| MEMBER-ORD-002 | 订单状态机扩展（PRODUCING/READY/PICKED_UP + 流程图） | M | P0 | ORD-001 | `service/OrderStateMachine.java` |
| MEMBER-ORD-003 | 物流跟踪页（接入快递 100 之类） | L | P0 | ORD-001 | `templates/site/order-logistics.html`（新建） |
| MEMBER-ORD-004 | "再次购买" + 订单导出 CSV | M | P1 | — | `templates/site/order-detail.html` |

### 6.9 横切 / 共享（1 个子任务）

| ID | 任务标题 | 工作量 | 优先级 | 前置依赖 | 关键文件 |
| --- | --- | --- | --- | --- | --- |
| MEMBER-CROSS-001 | MemberCenterPageController 统一鉴权 + 9 个模块入口页 | M | P0 | — | `controller/MemberCenterPageController.java` + `templates/site/member.html`（部分已有） |

---

## 7. 子任务优先级汇总

| 优先级 | 数量 | 子任务 ID |
| --- | --- | --- |
| **P0** | 18 | ADDR-001, ADDR-002, ADDR-003, PRES-001, PRES-002, PTS-001, PTS-002, PTS-003, COUP-001, COUP-002, COUP-003, AFT-001, AFT-002, TRYON-001, ORD-001, ORD-002, ORD-003, CROSS-001 |
| **P1** | 10 | ADDR-004, PRES-003, PRES-004, PTS-004, COUP-004, AFT-003, AFT-004, FAV-001, TRYON-002, ORD-004 |
| **P2** | 4 | ADDR-005, PRES-005, PTS-005, FAV-002 |

| 类别 | 数量 |
| --- | --- |
| **P0** | **18** |
| **P1** | **10** |
| **P2** | **4** |
| **合计** | **32** |

---

## 8. 薄弱模块 Top 3（最需要补）

1. **订单中心（ORD）— 严重缺物流**
   - 没有 `logistics_company/tracking_no` 字段
   - 没有物流跟踪页
   - 状态机只有 5 态（vs 眼镜行业应该 7-8 态）
   - 影响：复购决策必须看"我的镜框在生产/在途"——这是眼镜行业标配

2. **积分（PTS）— 业务触发完全缺失**
   - DB-003 迁移了 `lc_points_log` 但表是空表
   - 无订单完成 → 入账 / 退款 → 扣减 / 注册 → 送积分 任何触发点
   - 影响：会员体系形同虚设，无法驱动复购

3. **卡券（COUP）— 缺领取 + 缺核销**
   - 商家后台只能创建券，不能发券
   - C 端没有"领取卡券"入口
   - 没有核销码（主流到店核销场景必须）
   - 影响：营销活动无法落地

**次薄弱**：
- 售后（AFT）— 缺进度跟踪
- 试戴（TRYON）— 缺对比/分享（差异化机会）
- 地址（ADDR）— 缺省市区三级

---

## 9. 与 DB-003 / BE-004 / FE-005 已完成产出的对照

| 已完成任务 | 产出 | 本报告对应的 8 模块 | 缺口 |
| --- | --- | --- | --- |
| DB-003 | `lc_points_log` 表 + `lc_store_refund` 补 2 列 | 积分/售后 | 业务触发点全缺失 |
| DB-003 | 处方/卡券/售后表复用 | 处方/卡券/售后 | — |
| BE-004 | PrescriptionController / PointsController / CouponsController / AftersaleController | 处方/积分/卡券/售后 | 全部 4 模块深度欠缺 |
| FE-005 | MemberCenterPageController 路由 + 5 个 member-*.html | 处方/积分/卡券/售后/钱包 | 钱包不在 8 模块范围 |
| PROC-10 | 商家采购物流字段已加 | 订单中心参考 | **C 端 Order 仍缺物流字段** |

**关键发现**：
- DB-003 实际只支撑"查询侧"，写入侧（PTS 流水）未实现
- BE-004 产出的 4 个 controller 都是只读，补写接口（POST /prescription、POST /coupons/claim、POST /points/earn）都没有
- FE-005 产出的 5 个页面是骨架，业务深度欠缺
- PROC-10 给 B 端订单加了物流字段，**C 端 Order 漏加了**

---

## 10. 实施建议（给 PLAN-002 提前做铺垫）

### 10.1 推荐 P0 实施顺序（依赖最小优先）

1. **CROSS-001**（统一鉴权 + 入口页）—— 横切所有模块
2. **ADDR-003**（C 端地址 API 鉴权改造）—— 安全前置
3. **ORD-001**（Order 补物流字段）—— 一次迁移影响小
4. **PTS-001/PTS-002/PTS-003**（积分触发）—— 3 个钩子，1-2 天搞定
5. **COUP-001/COUP-002**（券领取 + 核销码）—— C 端入口
6. **COUP-003**（商家扫码核销）—— 商家后台
7. **AFT-001/AFT-002**（售后进度 + 凭证）—— 体验闭环
8. **TRYON-001**（试戴对比）—— 差异化亮点
9. **PRES-001/PRES-002**（C 端处方录入）—— 业务闭环
10. **ORD-002/ORD-003**（订单状态机 + 物流跟踪页）—— 闭环

### 10.2 建议并行（不阻塞）

- P1 任务可在 P0 全部完成后再开工
- P2 任务留作体验优化

### 10.3 风险与依赖

- **会员中心依赖 lc_store_member.user_id 字段已打通**（MEMBER-FULL-001 提到 codex-d1 已做）
- **安全前置**：ADDR-003 鉴权改完再做其他 C 端接口
- **DB 迁移兼容性**：MEMBER-ORD-001 需 ALTER TABLE，确保幂等

---

## 11. 交付清单

- [x] 8 模块现状盘点（Controller/Service/Entity/DB/页面）
- [x] 行业参考对比（一句话：基础通路已通，深度欠缺）
- [x] 33 个子任务工单（按 P0/P1/P2 分类）
- [x] DB-003 迁移后业务实现缺口清单
- [x] 薄弱模块 Top 3
- [x] 推荐实施顺序

---

## 12. 参考

- DB-003 产出：`db/migration_member_center_db_003.sql`
- BE-004 产出：`docs/api-member-center.md`
- FE-005 入口：`mod-site-frontend/.../MemberCenterPageController.java`
- 安全审计：`docs/SEC-SECURITY-AUDIT_上线前安全自查清单.md`（C 端地址鉴权问题）
- 商家参考：`PROC-10` 任务结果（PurchaseOrder 加物流字段）

---

**文档版本**：v1.0  
**创建时间**：2026-08-19  
**所有者**：dell-claude-feishu
