# LensCabin Claude Code 使用指南 (v10.0)

## 1. 系统速览

LensCabin 是面向眼镜行业的全链路新零售 SaaS 平台,采用「总部 + 门店」二级管理架构。

| 层级 | 应用 | 端口 | 入口 |
|------|------|------|------|
| 消费者 | mod-site-frontend | 8080 | https://lenscabin.com/ |
| API | mod-site-api | 8081 | https://lenscabin.com/api/ |
| SaaS+门店后台 | mod-admin | 8089 | https://lenscabin.com/admin/ |
| 商家后台 | mod-merchant | 8090 | https://lenscabin.com/merchant/ |

## 2. 关键技术栈

- **后端**: Java 17 + Spring Boot + JPA + Thymeleaf
- **数据库**: MySQL 8.0(70 张 lc_ 表)
- **前端**: Thymeleaf + Bootstrap 5.3.3 + Chart.js + Font Awesome
- **架构**: 7 Maven 模块(mod-common / mod-saas-core / mod-site-api / mod-site-frontend / mod-admin / mod-data-init / mod-merchant)
- **AI**: OmniRoute 网关 (priority-fallback 42 模型) + 4 探针(导购/盲盒/AI 开单/Marvis)
- **部署**: Nginx + 4 Java JAR + MySQL,生产绑 127.0.0.1

## 3. 代码模块布局

```
lenscabin-platform/
├── pom.xml                    根 reactor
├── mod-common/               共享 entity + repository(70 张 lc_ 表)
├── mod-saas-core/            Service 层(导购/盲盒/营销/财务/统计)
├── mod-site-api/             REST API(mod-site-api 端口)
├── mod-site-frontend/        消费者商城(8080)
├── mod-admin/                SaaS管理+门店后台(34 Controller, 8089)
├── mod-merchant/             商家后台 ERP(8090)
├── mod-data-init/            数据初始化
└── db/schema-mysql.sql       数据库 schema
```

## 4. 门店后台 12 大模块(mod-admin)

1. 📊 控制数据大屏(DashboardService + Chart.js)
2. 💳 交易管理(4 类订单 + 3 维度 + OrderStatisticsService)
3. 🧑‍💼 门店导购管理(GuideProfile + AiOrderService 16 参数)
4. 👓 商品管理(PurchaseOrder + TransferOrder + Stocktake)
5. 🏪 店铺装修(ShopTemplate + ImageAsset)
6. 📁 内容与短视频(ContentItem)
7. 🎉 营销中心(优惠券/秒杀/拼团/297 裂变/盲盒)
8. 💰 财务管理(Settlement + Withdrawal + Commission)
9. 🤖 马维斯虚拟办公室(AgentWorkflow n+8 流程)
10. ⚙️ 系统设置(ShippingZone 运费模板)

## 5. AI 能力集成

- **AI 开单助手**(AiOrderService):导购一句话发起开单,分步引导配镜参数
- **试戴机对接**(TryonDeviceController):设备→数据→导购→开单
- **盲盒抽奖**(BlindBoxService):概率计算+分天消费余额
- **马维斯 Agent**(MavisOfficeController):多 Agent 流程自动化 n+8
- **OmniRoute 网关**:priority-fallback 阶梯降级,失败自动切换下一家 AI

## 6. 常用操作

### 修改代码
```bash
cd /volume1/Download/workspace-java/lenscabin-platform
# 改完后编译
mvn clean compile -DskipTests -pl mod-admin -am
```

### 部署到生产
```bash
# 1. 打包
mvn clean package -DskipTests -Pprod

# 2. scp 4 个 JAR
scp -P 5366 mod-site-frontend/target/*.jar root@121.229.160.2:/opt/lenscabin/mod-site-frontend.jar
# 同样 4 个

# 3. 重启
ssh -p 5366 root@121.229.160.2 "/opt/lenscabin/service.sh restart"
```

### 数据库迁移
```bash
mysql -u root -p lenscabin_com < /volume1/Download/workspace-java/lenscabin-platform/db/schema-mysql.sql
```

## 7. 关键路径

| 用途 | 路径 |
|------|------|
| 架构图 | `lenscabin-platform/全景架构图_v10.0_现状校准版.txt` |
| 部署文档 | `lenscabin-platform/DEPLOY.md` |
| 一句话速通 | `00-一句话速通版.txt` |
| 启动提示词 | `00-AI会话启动提示词.txt` |
| 规矩 | `规矩文档.txt` (79 条) |
| 踩坑日志 | `踩坑日志.txt` (65+ 轮) |
| 会话记录 | `会话记录.md` (65+ 轮) |
| 工作规范 | `LensCabin-项目工作规范全册.txt` |
| 试戴机指南 | `lenscabin-platform/docs/AI试戴机使用指南.md` |
| API 文档 | `lenscabin-platform/docs/api.md` |

## 8. 常用 URL

| 服务 | URL |
|------|------|
| 消费者商城 | https://lenscabin.com |
| 门店后台 | https://lenscabin.com/admin/ |
| 商家后台 | https://lenscabin.com/merchant/ |
| AI 网关 | http://192.168.31.228:20128/dashboard |
| 日志中心 | http://192.168.31.228:20131 |
| 飞书通道 | http://192.168.31.228:20130 |
| 试戴看板 | https://lenscabin.com/admin/store/tryon/dashboard |

## 9. 重要规矩索引(参见规矩文档.txt)

- #25: 一图一文(改前必同步图谱)
- #26: 生产绑 127.0.0.1
- #27: -Pprod 编译
- #28: nginx 配置用 base64 传
- #29: sed 单词边界
- #30: factoryId 字段保留
- #35: 部署前检查 systemd
- #36: 前端页面统一原站设计
- #59: cc-connect dangerously_bypass
- #73: cc-connect 容器非 root
- #75: MCP 三层加载模型
- #76: 并发写规则 dedup
- #78: JAR 内静态资源非空
- #79: 生产必须 Java 反代

v10.0 | 2026-07-30 | 门店后台全链路

## 试戴机架构（2026-07-30 确认）

### 三层额度流
- SaaS(我们): 向火山/模型采购额度 → WholesaleQuotaTryon 给商家
- 商家(mod-merchant:8090): 充值付费 → 给门店分配额度 → StoreQuotaTryon
- 门店(mod-site-api:8081): 试戴消耗 → 先查余额 → 扣额度 → 调火山

### 试戴机架构
- 前端: ai-tryon-frontend (Vue3+Electron, 独立打包到触摸屏PC)
- 后端: 统一走主平台 mod-site-api:8081 (不走独立ai-tryon-backend)
- 火山调用归属: SaaS核心层 (mod-saas-core/HuoshanTryonService), 不是设备API层
- 两条生产路径: (A)门店自制作+代发快递 (B)商家批量下单+工厂生产

### 关键修正
- FaceAnalyzerService 当前是MOCK(图片长度%5随机), 需接入真实AI
- reportTryon 逻辑: 前置余额检查 → 先扣额度 → 再调火山API
- storeRecharge 逻辑: 扣商家额度 + 加门店额度 + 写 QuotaConsumption 流水
