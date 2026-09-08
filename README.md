# LensCabin Platform - 专业眼镜多租户平台

眼镜商城 + SaaS 管理 + 工厂分销 + AI 智能试戴 + 门店管理一站式平台。

## 技术栈

- **后端**: Java 17 + Spring Boot 3.2.5 + JPA (Hibernate) + Thymeleaf
- **前端**: Bootstrap 5 + Font Awesome + 微信小程序
- **构建**: Maven 多模块（7 模块）
- **数据库**: 开发 H2 内存 / 生产 MySQL 8
- **认证**: BCrypt 密码加密 + Session 三⻆色认证

## 项目结构

```
lenscabin-platform/
├── mod-common/              # 公共模块（44实体 + 43Repository）
├── mod-saas-core/           # SaaS 核心（多租户、AI Agent、支付、服务层）
├── mod-site-frontend/       # 消费者前端（9 Controller + 28模板）
├── mod-site-api/            # REST API（支付回调、试镜舱设备、微信登录）
├── mod-admin/               # SaaS/门店后台（25 Controller + 60模板）
├── mod-data-init/           # 数据初始化（Demo数据）
├── mod-factory/             # 工厂后台（5 Controller + 12模板）
├── lenscabin-miniapp/       # 微信小程序（8页面）
├── db/                      # MySQL Schema（44表）
└── Dockerfile.*             # Docker 构建文件
```

## 端口说明

| 端口 | 模块 | 用途 |
|------|------|------|
| 8080 | mod-site-frontend | 消费者线上商城 |
| 8081 | mod-site-api | 消费者 API + 试镜舱 |
| 8089 | mod-admin | SaaS平台 + 门店后台 |
| 8090 | mod-factory | 工厂后台 |

## 快速启动（开发模式）

### 前置条件

- JDK 17+
- Maven 3.8+

### 一键启动

```bash
# Windows
start-all.bat

# 或手动启动各模块
mvn spring-boot:run -pl mod-site-frontend
mvn spring-boot:run -pl mod-site-api
mvn spring-boot:run -pl mod-admin
mvn spring-boot:run -pl mod-factory
```

### 访问地址

| 入口 | URL | 默认账号 |
|------|-----|---------|
| 消费者商城 | http://localhost:8080 | 注册新用户 |
| 门店/SaaS后台 | http://localhost:8089/admin/login | admin / admin123 |
| 工厂后台 | http://localhost:8090/factory/login | 任意账号+ID=1 |

## Docker 部署（生产模式）

```bash
# 构建并启动全部服务
docker-compose up -d --build

# 查看日志
docker-compose logs -f

# 停止
docker-compose down
```

## 运行测试

```bash
# 全部测试（79个用例）
mvn test -pl mod-saas-core,mod-factory -am -DforkCount=0

# 仅服务层测试
mvn test -pl mod-saas-core -DforkCount=0

# 仅工厂集成测试（验证URL映射+数据隔离）
mvn test -pl mod-factory -am -DforkCount=0
```

## 架构图

```
SaaS平台(8089) ── 仪表盘/工厂CRUD/额度批发/操作日志
  └── 工厂后台(8090) ── 控制台/订单管理/商品CRUD/门店充值/财务
        └── 门店后台(8089) ── POS开单/处方/30+运营模块/Agent/报表
              ├── 线上商城(8080) ── 商品/购物车/下单→配镜单/AI试戴
              ├── API(8081) ── 支付/试镜舱/微信登录
              └── 微信小程序 ── 8页完整电商
```

## 功能清单

### SaaS 平台
- [x] 工厂管理（CRUD + 状态控制）
- [x] 额度批发（图生图按次 + 模型API按Token）
- [x] 操作日志审计
- [x] 多站点多租户

### 工厂后台
- [x] 控制台仪表盘
- [x] 订单管理（状态流转 + 时间线 + 来源追踪）
- [x] 商品管理（镜架 + 镜片 CRUD）
- [x] 门店管理 + 额度充值
- [x] 财务总览（门店额度分布）

### 门店后台
- [x] 配镜开单（含处方录入 + 取镜码自动生成）
- [x] 验光处方管理（16个专业参数）
- [x] 取镜核验（扫码/手机号/身份证）
- [x] 店铺装修 / 内容管理 / 营销活动
- [x] 库存管理（入库/出库/盘点/预警）
- [x] 预约 / 售后维修 / 退换货
- [x] 交接班 / 回访 / 消息通知
- [x] 数据报表（销量TOP10 + 营收构成 + 状态分布）
- [x] 马维斯办公室（9大AI Agent）
- [x] 试镜舱设备管理
- [x] 微信配置 / 线上商城配置

### 消费者端
- [x] 商品浏览 / 分类筛选 / 搜索
- [x] 购物车 / 下单 / 订单管理
- [x] AI 智能试戴
- [x] 评价系统
- [x] 地址管理
- [x] 微信小程序（8页面完整电商）

### AI 能力
- [x] 火山引擎图中图试戴（HMAC-SHA256 v4签名）
- [x] 商品上架 Agent（生成详情描述）
- [x] 内容营销 Agent（公众号文章）
- [x] 视频创作 Agent（短视频脚本）
- [x] 营销推广 Agent（活动方案）
- [x] 数据分析 Agent（经营诊断）
- [x] 售后服务 Agent（回复话术）
- [x] 邮件群发 / 语音外呼 / 视频分发
