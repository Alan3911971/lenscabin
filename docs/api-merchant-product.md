# API 契约：商家商品 CRUD（tigshop 参考补全字段版）

> 模块：mod-merchant（MerchantProductController）| 版本：v1.1 | 更新：2026-08-17
> 关联任务：MERCH-PRODUCT-TIG-001
> 参考：https://java-o2o.tigshop.cn/admin/product/list（列表）/product/publish（发布页）
> 说明：本版补全 13 个商品字段（表 + 实体已落地），以下契约覆盖列表/新增/编辑/删除/状态切换端点。

## 1. 字段清单（lc_merchant_product，28 列 = 15 旧 + 13 新）

### 原有字段（兼容不变）
| 字段 | 类型 | 说明 |
|---|---|---|
| id | BIGINT | 主键 |
| factory_id | BIGINT | 所属商家（自动取当前登录商家） |
| type | VARCHAR(20) | FRAME/LENS/SUNGLASSES/KIDS/SPORTS/READING/OTHER |
| name | VARCHAR(200) | 商品名称（必填） |
| brand | VARCHAR(100) | 品牌 |
| supply_price | DECIMAL(10,2) | 供货价（商家给门店） |
| retail_price | DECIMAL(10,2) | 建议零售价 |
| stock | INT | 商家总仓库存 |
| status | VARCHAR(20) | ACTIVE/INACTIVE |
| description | TEXT | 描述 |
| spec_json | TEXT | 类型特有属性 JSON（material/color/shape/refractiveIndex/features 等） |
| main_image | VARCHAR(500) | 主图 |
| images | VARCHAR(2000) | 多图 JSON 数组 |

### 新增字段（MERCH-PRODUCT-TIG-001，全部可空，默认值见迁移脚本）
| 字段 | 类型 | 说明 | tigshop 对应 |
|---|---|---|---|
| product_no | VARCHAR(50) | 货号/编码 | 编码货号 |
| market_price | DECIMAL(10,2) | 市场价 | 市场价 |
| cost_price | DECIMAL(10,2) | 成本价 | 成本价 |
| category_id | BIGINT | 分类 ID | 类目 |
| unit | VARCHAR(20) | 单位（副/瓶/盒） | 单位 |
| weight | DECIMAL(10,2) | 重量 kg（默认 0） | 重量 |
| sort_order | INT | 排序，小在前（默认 0） | 排序 |
| is_hot | TINYINT | 热销 1=是（默认 0） | 热销 |
| is_new | TINYINT | 新品 1=是（默认 0） | 新品 |
| is_recommend | TINYINT | 推荐 1=是（默认 0） | 推荐 |
| video | VARCHAR(500) | 视频 URL | 视频 |
| seo_keywords | VARCHAR(200) | SEO 关键词 | SEO链接/关键词 |
| barcode | VARCHAR(50) | 条码 | 条码 |

## 2. 端点

### 2.1 商品列表页
**GET** `/merchant/products?type={FRAME|LENS|...}` → Thymeleaf 页面 `products.html`
- 列表含：图片/名称/编码货号(product_no)/售价(supply_price+retail_price)/库存(stock)/是否上架(status)/排序(sort_order)
- 筛选：type tab（精品 is_hot / 热销 is_new / 新品 is_recommend 可作筛选 tab）

### 2.2 新增商品（表单 POST）
**POST** `/merchant/products/save`（`application/x-www-form-urlencoded`）

| 参数 | 必填 | 说明 |
|---|---|---|
| type | 是 | 商品类型 |
| name | 是 | 商品名称 |
| brand / supplyPrice / retailPrice / stock / description / specJson | 否 | 原有字段 |
| **productNo / marketPrice / costPrice / categoryId / unit / weight / sortOrder / isHot / isNew / isRecommend / video / seoKeywords / barcode** | 否 | **新增字段**（`@RequestParam` 同名，整数/小数自动绑定） |

成功 → `302 /merchant/products?type=xxx`（flash `success=商品已添加`）

### 2.3 编辑回显
**GET** `/merchant/products/edit/{id}` → Thymeleaf 页面 `product-form.html`（含全部新旧字段回显）

### 2.4 更新商品
**POST** `/merchant/products/update/{id}`（表单字段同 save，含 13 个新字段）→ 302 回列表

### 2.5 删除（移入回收站）
**POST** `/merchant/products/delete/{id}` → 302（flash `success=商品已删除`）

### 2.6 上架/下架切换
**POST** `/merchant/products/toggle-status/{id}` → JSON
```json
{ "success": true, "status": "ACTIVE" }
```

## 3. 数据库迁移

脚本：`lenscabin-platform/db/migration_merchant_product_tig_001.sql`
- 13 个 `ADD COLUMN`（幂等，information_schema 判断列存在性，可重复执行）
- 2 个索引：`idx_product_no(product_no)` / `idx_category(category_id)`
- 已在测试库执行验证（28 列确认）

## 4. 联调注意

- 新增字段 `@RequestParam` 绑定待商品页改版时在 `saveProduct/updateProduct` 接入（当前已能在表单提交，controller 需加对应参数才落库）
- `sortOrder` 等整数字段传 `0/1`；`isHot/isNew/isRecommend` 传 `1` 表示启用
- 契约文档同步更新于 `docs/api-merchant-product.md`
