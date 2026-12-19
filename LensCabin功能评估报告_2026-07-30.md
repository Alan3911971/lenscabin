# LensCabin 平台功能评估报告

> 日期: 2026-07-30 | 基于生产环境实际数据 + 代码审查

---

## 一、总览

| 状态 | 数量 | 说明 |
|------|------|------|
| ✅ 已完成 | 18 | 代码+页面+数据均就绪 |
| 🟡 半完成 | 14 | 代码/页面有，缺数据或配置 |
| ❌ 待开发 | 8 | 功能缺失或需要重大改造 |

---

## 二、✅ 已完成（可直接使用）

### 2.1 基础设施（4项）

| # | 功能 | 证据 |
|---|------|------|
| 1 | **4服务运行** | admin:8089, merchant:8090, frontend:8080, api:8081 全部HTTP 200 |
| 2 | **数据库90表** | MySQL 8.x，Hibernate自动建表，lc_前缀规范 |
| 3 | **Nginx反代** | lenscabin.com → 4服务路由，saas.lenscabin.com → 8089 |
| 4 | **SSH+宝塔** | 端口5366，Ed25519密钥，BaoPanel运维 |

### 2.2 门店后台 mod-admin（10项）

| # | 功能 | 页面路径 | 数据 |
|---|------|---------|------|
| 1 | **登录系统** | /admin/login (200) | 3个用户 |
| 2 | **首页仪表盘** | /admin/home | 2个站点 |
| 3 | **商品管理** | /admin/product | 9个商品 |
| 4 | **镜框库存** | /admin/store/inventory | 9条记录 |
| 5 | **订单管理** | /admin/order | 2个订单 |
| 6 | **SaaS配置** | /admin/saas/config | 21条配置 |
| 7 | **SaaS额度** | /admin/saas/quota | 1条批发额度 |
| 8 | **门店额度** | /admin/store/quota | 1条试戴余额 |
| 9 | **额度消耗** | QuotaConsumption | 9条消耗记录 |
| 10 | **试戴记录** | TryonRecord | 7条记录 |

### 2.3 商家后台 mod-merchant（2项）

| # | 功能 | 页面路径 | 数据 |
|---|------|---------|------|
| 1 | **登录系统** | /merchant/login (200) | 1个商家 |
| 2 | **门店管理+充值** | /merchant/store | 1个门店 |

### 2.4 消费者前端 mod-site-frontend（2项）

| # | 功能 | 页面路径 | 数据 |
|---|------|---------|------|
| 1 | **首页+商品列表** | / (200), /products (200) | 9个商品可浏览 |
| 2 | **登录注册** | /login (200), /register | 3个用户 |

---

## 三、🟡 半完成（代码有，缺数据/配置/测试）

### 3.1 额度体系（今天部署，待验证）

| 功能 | 状态 | 缺什么 |
|------|------|--------|
| 商家额度定价 | 代码✅页面✅ | lc_store_quota_pricing=0，需商家登录设置单价 |
| 门店购买额度 | 代码✅页面✅ | lc_store_quota_purchase=0，需门店登录购买 |
| AI试戴扣费 | 代码✅已集成 | HuoshanTryonService已重写，需真实试戴验证 |

**验证方法**: 用商家账号登录 → 设置定价 → 用门店账号购买 → 试戴一次看扣费

### 3.2 支付系统

| 功能 | 状态 | 缺什么 |
|------|------|--------|
| 支付回调 | 代码✅ | PaymentNotifyController存在 |
| 微信支付 | 代码框架✅ | ❌ 无真实商户号(appid/mchid) |
| 支付宝 | 代码框架✅ | ❌ 无真实商户号 |
| 会员钱包 | 代码✅页面✅ | lc_member_wallet=0，未使用 |

### 3.3 营销系统（模板全有，数据全空）

| 功能 | 模板 | Controller | 数据 |
|------|------|-----------|------|
| 优惠券 | coupon/form+list ✅ | CouponController ✅ | lc_coupon=0 ❌ |
| 限时抢购 | flash-sale/form+list ✅ | FlashSaleController ✅ | lc_flash_sale=0 ❌ |
| 团购 | group-buy/form+list ✅ | GroupBuyController ✅ | lc_group_buy=0 ❌ |
| 盲盒 | blind-box/form+list+prizes ✅ | BlindBoxController ✅ | lc_blind_box=0 ❌ |
| 裂变 | fission/form+list+rewards ✅ | FissionController ✅ | lc_fission_plan=0 ❌ |

### 3.4 社交系统

| 功能 | 状态 | 缺什么 |
|------|------|--------|
| 评价 | 代码✅ | lc_review=0，无用户评价 |
| 收藏 | 代码✅ | lc_favorite=0 |
| 社交动态 | 代码✅ | lc_social_comment=0, lc_social_like=0 |
| 内容管理 | 代码✅ | lc_content_item=0 |

### 3.5 微信生态

| 功能 | 状态 | 缺什么 |
|------|------|--------|
| 微信小程序 | 代码✅ | WechatMiniProgramService存在，❌ 无appid/secret |
| 公众号 | 代码✅ | WechatMpService存在，❌ 无appid/secret |
| 门店微信配置 | 代码✅ | StoreWechatController存在 |

### 3.6 AI功能

| 功能 | 状态 | 缺什么 |
|------|------|--------|
| AI试戴(火山) | 代码✅ | HuoshanTryonService已部署，需验证真实调用 |
| AI代理 | 代码✅ | AiAgentService存在，依赖OmniRoute |
| 面部分析 | 代码✅ | FaceAnalyzerService存在 |
| 镜框推荐 | 代码✅ | FrameRecommenderService存在 |
| AI办公(Mavis) | 代码✅ | MavisWorkflowService存在，页面有 |
| AI ERP代理 | 代码✅ | ErpAiAgentService存在 |

### 3.7 商家ERP

| 功能 | 状态 | 缺什么 |
|------|------|--------|
| BOM物料 | 代码✅模板✅ | lc_merchant_bom_item=0 |
| 工单管理 | 代码✅模板✅ | lc_merchant_work_order=0 |
| 质检 | 代码✅模板✅ | lc_merchant_qc=0 |
| 计件工资 | 代码✅模板✅ | lc_merchant_piece_wage=0 |
| 供应商管理 | 代码✅模板✅ | 无数据 |

---

## 四、❌ 待开发/待修复

### P0 紧急

| # | 问题 | 说明 |
|---|------|------|
| 1 | **API /health 500错误** | /api/v1/health 返回500，需修复 |
| 2 | **前端 /orders 404** | 消费者订单页404，需检查Controller路由 |

### P1 重要

| # | 功能 | 说明 |
|---|------|------|
| 3 | **159试戴机重装** | Windows Dell已清除，需从NAS获取kiosk源码重新部署 |
| 4 | **Redis Session** | 当前用内存Session，多实例会丢失登录状态 |
| 5 | **支付通道接入** | 需要真实的微信/支付宝商户号 |
| 6 | **ICP备案** | 目前用IP访问，需备案后绑定域名 |

### P2 优化

| # | 功能 | 说明 |
|---|------|------|
| 7 | **监控告警** | 无Prometheus/Grafana，服务挂了无感知 |
| 8 | **自动备份** | MySQL无定时备份策略 |
| 9 | **CDN加速** | 静态资源无CDN |
| 10 | **日志收集** | 日志分散在各服务logs目录，无集中收集 |
| 11 | **邮件/SMS通知** | EmailMarketingService代码有，无SMTP配置 |
| 12 | **多租户隔离测试** | 多门店数据隔离未做压力测试 |

---

## 五、数据总览

```
有数据的表 (12/90):
  lc_site:             2    站点
  lc_site_user:        3    用户
  lc_product:          9    商品
  lc_frame:            9    镜框
  lc_order:            2    订单
  lc_order_item:       2    订单明细
  lc_store:            1    门店
  lc_factory:          1    商家
  lc_store_staff:      1    员工
  lc_saas_config:      21   配置项
  lc_store_frame_inventory: 9  库存
  lc_quota_consumption:     9  额度消耗
  lc_tryon_record:          7  试戴记录
  lc_wholesale_quota_tryon: 1  批发额度
  lc_store_quota_tryon:     1  门店额度

空表 (78/90):
  所有营销表、社交表、支付表、ERP表、微信表均为0行
```

---

## 六、建议优先级

### 立即可做（1-2天）
1. 修复 API /health 500
2. 修复前端 /orders 404
3. 验证今天部署的额度流转功能
4. 录入测试数据（分类、更多商品）

### 短期（1-2周）
5. 接入真实支付（微信/支付宝商户号申请）
6. 159试戴机重装部署
7. Redis Session改造

### 中期（1个月）
8. ICP备案+域名绑定
9. 监控告警搭建
10. 自动备份策略

---

*评估完成。如需详细查看某个模块的代码实现，随时说。*
