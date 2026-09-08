# MEMBER-CENTER-PLAN-002 会员中心产品方案 + 数据库缺口表清单

| 项目 | 内容 |
| --- | --- |
| 任务 ID | MEMBER-CENTER-PLAN-002 |
| 任务名称 | 输出产品方案 + 数据库缺口表清单(P0/P1/P2) |
| 产出者 | codex-d1（2026-08-30） |
| 上游依赖 | MEMBER-CENTER-SCOPE-001（dell-claude-feishu，已 done） |
| 下游衔接 | MEMBER-CENTER-TEST-006（codex-d2 测试）/ MEMBER-CENTER-DEPLOY-007（hermes 部署） |
| 数据来源 | SCOPE-001 调研文档(541行) + codex-d1 数据库缺口分析(121 entity vs 90 schema+migration) |

---

## 0. 摘要

- 产品目标：会员中心从"基础通路已通"升级到"业务深度可用"，重点补齐 3 大硬伤（物流跟踪/积分触发/卡券核销）+ 1 个差异化亮点（试戴对比）
- 数据库缺口：**34 缺失表 + 20 表缺 112 列**（对比 121 entity vs 90 schema+migration）
- 会员中心相关 P0 缺口：4 张表/27 列需 migration
- 子任务总计 32 个（P0=18 / P1=10 / P2=4），来自 SCOPE-001
- 推荐 P0 实施顺序：CROSS-001 → ADDR-003 → ORD-001 → PTS-001~003 → COUP-001~003 → AFT-001~002 → TRYON-001 → PRES-001~002 → ORD-002~003

---

## 1. 产品方向

### 1.1 定位
眼镜行业 SaaS 会员中心，核心价值链：验光处方 → 选款试戴 → 下单支付 → 生产物流 → 售后复购

### 1.2 P0 目标（必须）
1. 安全前置：C 端 API 统一鉴权（从 session 取 userId，禁止前端传）
2. 订单闭环：物流跟踪 + 状态机扩展（7 态覆盖眼镜行业全流程）
3. 积分激活：订单完成→入账 / 退款→扣减 / 注册→赠送，三个触发点打通流水表
4. 卡券闭环：C 端领取 + 核销码 + 商家扫码核销
5. 售后可见：进度跟踪 + 凭证上传
6. 试戴差异化：对比功能（2 张并排 + 标尺）

### 1.3 P1 目标（重要）
- 处方过期提醒 + 历史关联
- 积分过期定时器 + 会员等级规则
- 券过期状态机 + 购买返券
- 售后物流寄回 + 进度推送
- 店铺收藏 + 收藏分组
- 试戴分享 + 再次购买
- 订单导出

### 1.4 P2 目标（体验）
- 地址标签 + 身份证字段
- 处方左右眼对比图
- 积分商城
- 降价提醒

---

## 2. 数据库缺口表清单

### 2.1 P0 — 会员中心核心缺口

#### 2.1.1 lc_spectacle_order（缺 38 列）
> 影响范围：订单中心、物流跟踪、处方关联、营销活动
> 已知问题：ddl-auto=validate 时容器启动崩溃，ddl-auto=update 自动补列但无 schema 记录

| 列名 | 类型建议 | 用途 |
|------|---------|------|
| process_mode | VARCHAR(20) | 加工方式(原镜装配/新镜加工) |
| delivery_mode | VARCHAR(20) | 配送方式(到店取/邮寄) |
| express_company | VARCHAR(50) | 快递公司 |
| express_no | VARCHAR(50) | 快递单号 |
| receiver_name | VARCHAR(50) | 收货人 |
| receiver_phone | VARCHAR(20) | 收货电话 |
| receiver_address | VARCHAR(500) | 收货地址 |
| payment_method | VARCHAR(20) | 支付方式 |
| urgent | TINYINT DEFAULT 0 | 是否加急 |
| pickup_code | VARCHAR(20) | 取镜码 |
| picked_up_by | VARCHAR(50) | 取镜人 |
| pickup_method | VARCHAR(20) | 取镜方式 |
| order_source | VARCHAR(20) | 订单来源 |
| channel_type | VARCHAR(20) | 渠道类型 |
| blind_box_discount | DECIMAL(10,2) | 盲盒折扣 |
| actual_pay_amount | DECIMAL(10,2) | 实付金额 |
| order_type | VARCHAR(20) | 订单类型 |
| sub_order_type | VARCHAR(20) | 子订单类型 |
| channel_name | VARCHAR(100) | 渠道名称 |
| processing_status | VARCHAR(20) | 加工状态 |
| processing_node | VARCHAR(50) | 当前工序 |
| processor_name | VARCHAR(50) | 加工人 |
| left_sph | DECIMAL(5,2) | 左眼球镜 |
| left_cyl | DECIMAL(5,2) | 左眼柱镜 |
| left_pd | DECIMAL(5,2) | 左眼瞳距 |
| right_sph | DECIMAL(5,2) | 右眼球镜 |
| right_cyl | DECIMAL(5,2) | 右眼柱镜 |
| right_pd | DECIMAL(5,2) | 右眼瞳距 |
| lens_specs | VARCHAR(500) | 镜片规格 |
| has_prescription_service | TINYINT DEFAULT 0 | 是否有验光服务 |
| marketing_type | VARCHAR(20) | 营销类型 |
| marketing_code | VARCHAR(50) | 营销编码 |
| marketing_name | VARCHAR(100) | 营销名称 |
| original_amount | DECIMAL(10,2) | 原始金额 |
| discount_amount | DECIMAL(10,2) | 折扣金额 |
| group_role | VARCHAR(20) | 拼团角色 |
| group_status | VARCHAR(20) | 拼团状态 |
| fission_level | VARCHAR(20) | 裂变层级 |

#### 2.1.2 lc_coupon（缺 7 列）
> 影响范围：卡券模块
> 已知问题：lenscabin-factory 容器 schema 校验崩溃的直接原因

| 列名 | 类型建议 | 用途 |
|------|---------|------|
| coupon_no | VARCHAR(50) | 券编号 |
| channel | VARCHAR(20) DEFAULT 'ALL' | 渠道(STORE/ONLINE/CHANNEL/ALL) |
| applicable_scope | VARCHAR(20) DEFAULT 'ALL' | 适用范围(ALL/CATEGORY/PRODUCT) |
| applicable_category | VARCHAR(100) | 适用品类 |
| stack_rule | VARCHAR(20) DEFAULT 'EXCLUSIVE' | 叠加规则(STACK/EXCLUSIVE) |
| refund_rule | VARCHAR(20) DEFAULT 'NO_RETURN' | 退款规则(RETURN/NO_RETURN) |
| remark | TEXT | 备注 |

#### 2.1.3 lc_tryon_record（缺 7 列）
> 影响范围：试戴记录对比功能

| 列名 | 类型建议 | 用途 |
|------|---------|------|
| customer_id | BIGINT | 顾客ID |
| source | VARCHAR(20) | 来源(ONLINE/TRYON) |
| device_sn | VARCHAR(50) | 设备序列号 |
| snapshot_url | VARCHAR(500) | 快照URL |
| result_image | VARCHAR(500) | 结果图URL |
| face_data | TEXT | 面部数据 |
| action | VARCHAR(20) | 操作类型 |

#### 2.1.4 lc_store_refund（缺 5 列）
> 影响范围：售后进度跟踪

| 列名 | 类型建议 | 用途 |
|------|---------|------|
| order_source | VARCHAR(20) | 订单来源 |
| after_sale_type | VARCHAR(20) | 售后类型 |
| warranty_status | VARCHAR(20) | 保修状态 |
| old_prescription | TEXT | 旧处方 |
| new_prescription | TEXT | 新处方 |

### 2.2 P0 — 缺失整表

| 表名 | 列数 | 模块 | 用途 |
|------|------|------|------|
| lc_order | 7 | 订单中心 | C 端订单主表 |
| lc_order_item | 6 | 订单中心 | 订单明细 |
| lc_prescription_package | 2 | 验光处方 | 处方套餐 |

### 2.3 P1 — 会员中心周边缺口

| 表 | 缺口 | 列 |
|----|------|-----|
| lc_store_member | 缺 1 列 | channel（migration 已补，需确认） |
| lc_store_staff | 缺 1 列 | status |
| lc_store_decoration | 缺 1 列 | primary_color |
| lc_store_shift | 缺 1 列 | difference |

### 2.4 P2 — 非会员中心缺口（ERP/营销/库存等，后续处理）

**缺失表（34 个）**：lc_brand, lc_cart_item, lc_distribute, lc_face_recommend, lc_factory_disabled, lc_group_buy_level, lc_inbound_order, lc_inbound_order_item, lc_merchant_bom_item, lc_merchant_customer, lc_multi_discount, lc_notification, lc_outbound_order, lc_outbound_order_item, lc_payment_record, lc_price_zone, lc_site_pay_config, lc_store_config, lc_store_media, merchant_inventory_op, merchant_material, merchant_material_transaction, merchant_piece_rate_wage, merchant_quality_inspection, merchant_sales_order, merchant_work_order, merchant_work_order_process, store_product, store_quota_pricing, store_quota_purchase, store_role_permission

**缺失列**：lc_factory(6), lc_flash_sale(6), lc_group_buy(7), lc_merchant_product(6), lc_product(7), lc_purchase_order(5), lc_review(4), lc_frame(4), lc_stock_in_log(3), lc_stock_out_log(2), lc_store(2)

---

## 3. Migration SQL 计划

### 3.1 P0 Migration（会员中心，立即执行）

```
migration_member_center_p0_20260830.sql
  - ALTER TABLE lc_spectacle_order ADD COLUMN ... (38 列)
  - ALTER TABLE lc_coupon ADD COLUMN ... (7 列)
  - ALTER TABLE lc_tryon_record ADD COLUMN ... (7 列)
  - ALTER TABLE lc_store_refund ADD COLUMN ... (5 列)
  - CREATE TABLE lc_order ... (7 列)
  - CREATE TABLE lc_order_item ... (6 列)
  - CREATE TABLE lc_prescription_package ... (2 列)
  - ALTER TABLE lc_address ADD COLUMN province VARCHAR(50), city VARCHAR(50), district VARCHAR(50) (ADDR-001)
```

### 3.2 P1 Migration

```
migration_member_center_p1_20260830.sql
  - ALTER TABLE lc_store_staff ADD COLUMN status VARCHAR(20) DEFAULT 'ACTIVE'
  - ALTER TABLE lc_store_decoration ADD COLUMN primary_color VARCHAR(20)
  - ALTER TABLE lc_store_shift ADD COLUMN difference DECIMAL(10,2)
```

### 3.3 P2 Migration（ERP，后续）

34 张缺失表 + 若干列，按模块分批处理，不在本任务范围。

---

## 4. 子任务注册清单（32 个）

### P0（18 个）

| ID | 任务 | 模块 | 工作量 | DB 缺口 |
|----|------|------|--------|---------|
| MEMBER-CROSS-001 | 统一鉴权+9模块入口 | 横切 | M | — |
| MEMBER-ADDR-001 | Address 加 province/city/district | 地址 | M | 3 列 |
| MEMBER-ADDR-002 | 省市区三级联动前端 | 地址 | M | — |
| MEMBER-ADDR-003 | C 端地址 API 鉴权改造 | 地址 | M | — |
| MEMBER-PRES-001 | C 端处方录入/上传页面 | 处方 | L | — |
| MEMBER-PRES-002 | PrescriptionController POST 创建 | 处方 | M | — |
| MEMBER-PTS-001 | 订单完成自动入账 EARN | 积分 | M | — |
| MEMBER-PTS-002 | 订单退款扣减 USE | 积分 | M | — |
| MEMBER-PTS-003 | 注册送积分 | 积分 | S | — |
| MEMBER-COUP-001 | C 端领取卡券接口 | 卡券 | M | — |
| MEMBER-COUP-002 | 核销码+QR展示 | 卡券 | M | — |
| MEMBER-COUP-003 | 商家扫码核销 | 卡券 | L | — |
| MEMBER-AFT-001 | 售后进度跟踪 | 售后 | M | 5 列 |
| MEMBER-AFT-002 | 上传凭证(最多9张) | 售后 | M | — |
| MEMBER-TRYON-001 | 试戴对比(2张并排) | 试戴 | L | 7 列 |
| MEMBER-ORD-001 | Order 补物流字段+迁移 | 订单 | M | 38 列 |
| MEMBER-ORD-002 | 订单状态机扩展(7态) | 订单 | M | — |
| MEMBER-ORD-003 | 物流跟踪页 | 订单 | L | — |

### P1（10 个）

| ID | 任务 | 模块 | 工作量 |
|----|------|------|--------|
| MEMBER-ADDR-004 | 默认地址唯一校验 | 地址 | S |
| MEMBER-PRES-003 | 处方过期检查(24月) | 处方 | S |
| MEMBER-PRES-004 | 处方 vs 历史订单关联 | 处方 | M |
| MEMBER-PTS-004 | 积分过期 cron | 积分 | M |
| MEMBER-COUP-004 | 过期 cron+状态机 | 卡券 | M |
| MEMBER-AFT-003 | 物流寄回(运单号) | 售后 | M |
| MEMBER-AFT-004 | 售后进度推送 | 售后 | M |
| MEMBER-FAV-001 | 店铺收藏 | 收藏 | M |
| MEMBER-TRYON-002 | 试戴分享(短链+海报) | 试戴 | L |
| MEMBER-ORD-004 | 再次购买+导出CSV | 订单 | M |

### P2（4 个）

| ID | 任务 | 模块 | 工作量 |
|----|------|------|--------|
| MEMBER-ADDR-005 | 地址标签+身份证 | 地址 | S |
| MEMBER-PRES-005 | 左右眼对比图 | 处方 | S |
| MEMBER-PTS-005 | 积分商城 | 积分 | XL |
| MEMBER-FAV-002 | 收藏分组 | 收藏 | L |

---

## 5. 推荐 P0 实施顺序（依赖最小优先）

1. **CROSS-001** 统一鉴权（横切所有模块，安全前置）
2. **ADDR-003** C 端地址 API 鉴权（安全前置）
3. **ORD-001** Order 补物流字段+迁移（一次迁移影响小）
4. **PTS-001/002/003** 积分触发（3 个钩子，1-2 天）
5. **COUP-001/002** 券领取+核销码（C 端入口）
6. **COUP-003** 商家扫码核销（商家后台）
7. **AFT-001/002** 售后进度+凭证（体验闭环）
8. **TRYON-001** 试戴对比（差异化亮点）
9. **PRES-001/002** C 端处方录入（业务闭环）
10. **ORD-002/003** 订单状态机+物流跟踪页（闭环）
11. **ADDR-001/002** 省市区三级（可与以上并行）

---

## 6. 风险与依赖

- 安全前置：ADDR-003/CROSS-001 鉴权改完再做其他 C 端接口
- DB 迁移兼容性：所有 ALTER TABLE 需 IF NOT EXISTS 幂等
- ddl-auto=update 生产自动补列，但 schema 文件必须同步，避免 validate 模式崩溃
- 会员中心依赖 lc_store_member.user_id 已打通（MEMBER-FULL-001 已完成）
- TEST-006（codex-d2）当前 10%，测试 jar 就绪但端到端未跑完
