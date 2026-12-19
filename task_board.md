# LensCabin 任务板 (Task Board)

> 自动生成: 2026-07-30 | 状态: 待启动

---

## 🔴 P0 紧急（本周必须完成）

### Task-001: 修复API /health 500
- **bot**: codex-feishu
- **状态**: pending
- **描述**: /api/v1/health 返回500，需在SiteApiController添加健康检查端点
- **文件**: mod-site-api/.../controller/SiteApiController.java
- **验收**: curl http://localhost:8081/api/v1/health 返回200 + JSON
- **工时**: 0.5天

### Task-002: 修复前端 /orders 404
- **bot**: kimicode
- **状态**: pending
- **描述**: 消费者端 /orders 返回404，检查OrderController路由
- **文件**: mod-site-frontend/.../controller/OrderController.java
- **验收**: curl http://localhost:8080/orders 返回200
- **工时**: 0.5天

### Task-003: 额度流转端到端验证
- **bot**: codex-feishu (开发) + dell-claude-feishu (验收)
- **状态**: pending
- **depends_on**: Task-005
- **描述**: 验证3级额度流转完整链路
- **步骤**:
  1. 商家登录 → /merchant/quota/store-pricing 设置定价
  2. 门店登录 → /admin/store/quota/purchase 购买额度
  3. 商家确认 → 余额增加
  4. AI试戴 → 扣除余额
  5. 门店查看余额变化
- **验收**: lc_store_quota_pricing>0, 余额正确变化
- **工时**: 1天

---

## 🟡 P1 重要（第1-2周）

### Task-004: 修复前端页面问题
- **bot**: kimicode
- **状态**: pending
- **描述**: 
  1. 门店额度页面样式检查 (admin/store/quota/*)
  2. 商家额度页面样式检查 (merchant/quota/*)
  3. CSS引用正确性
- **验收**: 所有新页面样式正常
- **工时**: 1天

### Task-005: 录入基础测试数据
- **bot**: codex-feishu
- **状态**: pending
- **描述**: 为各功能模块录入测试数据
- **内容**:
  1. 分类: 太阳镜/近视镜/老花镜/隐形眼镜/运动镜
  2. 商品: 补到20+个
  3. 门店: 补到3个
  4. 用户: 门店管理员/导购/消费者各1个
- **验收**: 各页面有数据展示
- **工时**: 1天

### Task-006: 微信支付接入
- **bot**: codex-feishu
- **状态**: pending
- **blocked_by**: 需要用户提供微信商户号
- **描述**: 
  1. 微信JSAPI支付
  2. 微信Native扫码支付
  3. 支付回调处理
  4. 退款接口
- **验收**: 沙箱支付成功
- **工时**: 3天

### Task-007: 支付宝支付接入
- **bot**: codex-feishu
- **状态**: pending
- **blocked_by**: 需要用户提供支付宝商户号
- **描述**: 支付宝网页支付+回调+退款
- **验收**: 沙箱支付成功
- **工时**: 2天

### Task-008: 营销功能数据与流程
- **bot**: codex-feishu
- **状态**: pending
- **depends_on**: Task-005
- **描述**: 优惠券/抢购/团购/盲盒/裂变完整流程
- **验收**: 各营销流程可走通
- **工时**: 3天

---

## 🟢 P2 优化（第3-4周）

### Task-009: 159试戴机重装部署
- **bot**: claude-feishu
- **状态**: pending
- **blocked_by**: 需要159设备在线
- **描述**: 
  1. 创建 C:\kiosk\ 目录
  2. 部署 uplink-server.cjs
  3. 部署 Vue3 前端
  4. 配置 API 指向
  5. 创建自启动脚本
- **验收**: 试戴机可拍照→AI处理→显示结果
- **工时**: 2天

### Task-010: Redis Session改造
- **bot**: codex-feishu
- **状态**: pending
- **描述**: 
  1. 安装Redis
  2. 添加spring-session-data-redis
  3. 4个服务共享Session
- **验收**: Session跨服务一致
- **工时**: 2天

### Task-011: 监控告警
- **bot**: codex-feishu
- **状态**: pending
- **depends_on**: Task-001
- **描述**: 健康检查脚本+飞书webhook告警
- **验收**: 服务挂掉5分钟内收到告警
- **工时**: 2天

### Task-012: 数据库自动备份
- **bot**: codex-feishu
- **状态**: pending
- **描述**: mysqldump定时备份+7天轮转+NAS存储
- **验收**: 每日凌晨自动备份
- **工时**: 1天

### Task-013: 前端营销页面
- **bot**: kimicode
- **状态**: pending
- **depends_on**: Task-008
- **描述**: 消费者端优惠券/抢购/团购/盲盒页面
- **验收**: 页面可访问，交互正常
- **工时**: 3天

### Task-014: 微信小程序对接
- **bot**: codex-feishu + kimicode
- **状态**: pending
- **blocked_by**: 需要用户提供小程序凭证
- **描述**: 微信登录+小程序嵌入+支付
- **验收**: 小程序可完整购物流程
- **工时**: 4天

---

## 依赖图

```
Task-005 (测试数据) ──→ Task-003 (额度验证) ──→ Task-008 (营销功能)
                                           └──→ Task-013 (营销页面)

Task-001 (API修复) ──→ Task-011 (监控告警)
Task-002 (前端修复) ──→ Task-004 (前端样式)

[需用户提供] ──→ Task-006 (微信支付)
[需用户提供] ──→ Task-007 (支付宝)
[需用户提供] ──→ Task-014 (小程序)
[需159在线] ──→ Task-009 (试戴机)
```

---

## 当前可立即启动的任务

无需等待、无需依赖、可立即开始：

1. **Task-001** → codex-feishu: 修复API /health 500
2. **Task-002** → kimicode: 修复前端 /orders 404
3. **Task-005** → codex-feishu: 录入测试数据
4. **Task-004** → kimicode: 前端页面样式检查
5. **Task-012** → codex-feishu: 数据库自动备份

---

*任务板更新时间: 2026-07-30 22:30*
