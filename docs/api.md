# LensCabin API 文档 (v10.0)

## 一、基础信息

- Base URL: `https://lenscabin.com`
- API 路径前缀: `/api/v1/`
- 认证: Session Cookie(JSESSIONID)
- Content-Type: `application/json`

## 二、消费者 API (mod-site-api :8081)

### 2.1 商品
```http
GET /api/v1/products
GET /api/v1/products/{id}
GET /api/v1/categories
```

### 2.2 购物车
```http
GET /api/v1/cart
POST /api/v1/cart/add
PUT /api/v1/cart/update
DELETE /api/v1/cart/{id}
```

### 2.3 订单
```http
POST /api/v1/orders
GET /api/v1/orders
GET /api/v1/orders/{id}
POST /api/v1/orders/{id}/pay
```

### 2.4 试戴机对接
```http
POST /api/v1/tryon-record
GET  /api/v1/tryon-record?storeId=1
GET  /api/v1/tryon-record/{id}
```

### 2.5 地址/评价/收藏
```http
GET  /api/v1/address
POST /api/v1/address
DELETE /api/v1/address/{id}

GET  /api/v1/reviews?productId=1
POST /api/v1/reviews

GET  /api/v1/favorites
POST /api/v1/favorites/toggle
```

## 三、门店后台 API (mod-admin :8089)

### 3.1 导购管理
```http
GET    /admin/store/guide/                   列表
GET    /admin/store/guide/add                新增表单
GET    /admin/store/guide/edit/{id}          编辑表单
POST   /admin/store/guide/save               保存
GET    /admin/store/guide/detail/{id}        详情
```

### 3.2 导购订单(AI 开单)
> 门店后台实际部署在 mod-merchant(:8090)，本节列的是**真实存在**的路径。
> 下方 `/admin/store/guide-order/*` 那组属于 mod-admin(:8089)，是另一套服务，登录态不通。

```http
# 门店后台 · 真实可用（mod-merchant :8090）
GET    /merchant/guide-orders?tryonRecordId={id}   开单页（带试戴记录预填）
GET    /merchant/guide-orders/from-tryon/{id}      试戴转化的数据读取（只读，不写库）
POST   /merchant/guide-orders/save                 保存订单
POST   /merchant/guide-orders/claim-tryon          认领/分配试戴记录
POST   /merchant/api/pay/native                    AI 草稿确认开单 + 生成付款码
GET    /merchant/api/pay/status?orderId=           支付状态轮询

# mod-admin :8089（另一套服务，门店日常不用）
GET    /admin/store/guide-order/              列表
GET    /admin/store/guide-order/create        手动开单
POST   /admin/store/guide-order/save          保存订单
GET    /admin/store/guide-order/ai-chat       AI 对话开单页
POST   /admin/store/guide-order/ai-confirm    AI 确认步骤
POST   /admin/store/guide-order/ai-submit     AI 提交订单
GET    /admin/store/guide-order/detail/{id}   订单详情
POST   /admin/store/guide-order/update-status/{id}  状态流转
```

### 3.3 盲盒营销
```http
GET    /admin/store/blind-box/               活动列表
GET    /admin/store/blind-box/add            新增活动
GET    /admin/store/blind-box/edit/{id}      编辑活动
POST   /admin/store/blind-box/save           保存
GET    /admin/store/blind-box/{id}/prizes     奖品池
POST   /admin/store/blind-box/{id}/prizes/save  添加奖品
GET    /admin/store/blind-box/records        开盒记录
```

### 3.4 营销中心
```http
优惠券:
GET    /admin/store/coupon/                 列表
GET    /admin/store/coupon/add              新增
POST   /admin/store/coupon/save             保存

秒杀:
GET    /admin/store/flash-sale/              列表
POST   /admin/store/flash-sale/save          保存

拼团:
GET    /admin/store/group-buy/               列表
POST   /admin/store/group-buy/save           保存

297 裂变:
GET    /admin/store/fission/                 列表
GET    /admin/store/fission/rewards          奖励记录
```

### 3.5 财务
```http
GET    /admin/store/finance/                  概览
GET    /admin/store/finance/settlements       对账单
GET    /admin/store/finance/withdrawals       提现
POST   /admin/store/finance/withdrawal/apply  申请提现
GET    /admin/store/finance/commissions      佣金
POST   /admin/store/finance/commission/calc  计算佣金
```

### 3.6 商品库存
```http
GET    /admin/store/inventory2/              总览
GET    /admin/store/inventory2/purchase      采购
POST   /admin/store/inventory2/purchase/save  采购入库
GET    /admin/store/inventory2/transfer      调拨
GET    /admin/store/inventory2/stocktake      盘点
GET    /admin/store/inventory2/alerts         库存预警
```

### 3.7 店铺装修
```http
GET    /admin/store/shop-design/templates     模板
GET    /admin/store/shop-design/images        图库
GET    /admin/store/shop-design/brand         品牌
```

### 3.8 内容/短视频
```http
GET    /admin/store/content2/                 内容列表
GET    /admin/store/content2/videos          视频列表
```

### 3.9 马维斯
```http
GET    /admin/store/mavis2/                   流程监控
GET    /admin/store/mavis2/workflow/{id}      流程详情
```

### 3.10 业绩报表
```http
GET    /admin/store/guide-report/             业绩总览
GET    /admin/store/guide-report/detail/{id} 个人业绩
GET    /admin/store/guide-report/tryon-stats  试戴统计
```

### 3.11 系统设置
```http
GET    /admin/store/shipping/                 运费模板
GET    /admin/store/shipping/add             新增
POST   /admin/store/shipping/save            保存
```

## 四、SaaS 管理 API (mod-admin :8089 /admin/saas/*)

```http
GET    /admin/saas/factories                  商家管理
GET    /admin/saas/config                     系统配置
GET    /admin/quota/tryon                     额度管理
GET    /admin/quota/purchases                 采购记录
GET    /admin/quota/recharge                  充值
GET    /admin/billing                         收费
GET    /admin/orders                          订单总台账
GET    /admin/products                        商品总台账
```

## 五、商家后台 API (mod-merchant :8090)

```http
GET    /merchant/                              控制台
GET    /merchant/stores                        门店管理
GET    /merchant/erp/materials                 物料
GET    /merchant/erp/work-orders               工单
GET    /merchant/erp/kanban                    车间看板
GET    /merchant/finance                       财务
```

## 六、试戴机回调

```http
POST /api/v1/tryon-record
Content-Type: application/json

{
  "customerId": 123,
  "storeId": 1,
  "source": "DEVICE",
  "deviceSn": "TRYON-2026-001",
  "frameId": 5,
  "frameName": "经典TR90",
  "snapshotUrl": "https://...",
  "resultImage": "data:image/...",
  "faceData": "{}",
  "action": "TRYON",
  "durationSec": 45
}
```

响应 200 + 试戴记录 ID + 归属导购 ID

## 七、AI 接口

```http
POST /admin/store/guide-order/ai-start
Body: {"input": "开一副经典TR90镜框订单"}
响应: {"step": "CONFIRM_PRODUCT", "frameId": 5, "messages": [...]}

POST /admin/store/guide-order/ai-confirm
Body: {"input": "确认"}
响应: {"step": "LENS_PARAMS", "messages": ["请录入配镜参数..."]}

POST /admin/store/guide-order/ai-submit
响应: {"orderNo": "LC20260730..."}
```

v10.0 | 2026-07-30 | 全链路 API
