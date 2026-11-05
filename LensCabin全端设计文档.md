# LensCabin 全端设计文档

> **文档地位：全平台唯一设计真源（Single Source of Truth）。**
> **执行铁律（规矩 291）：任何改动，先更新本文档，再动手开发；已开发上线的，以线上实况为准回填本文档。禁止「先改代码、文档随缘」。**
> 建立时间：2026-11-05 ｜ 口径基线：2026-11-04 生产拓扑实测校准 + git 工作区实况
> 配套文件：`规矩文档.txt`（行为规矩）/ `踩坑日志.md`（教训）/ `共享记忆.md`（过程史）/ `知识图谱.md`（节点事实）/ `工作面板.md`（任务）。**冲突裁决顺序：本文档（设计「应该是什么」）> 线上实况 > 知识图谱 > 共享记忆。** 踩坑日志的教训永远优先于任何文档的「理想设计」。

---

## 0. 如何使用本文档（先读这段再干活）

1. **改任何东西之前**：在本文档找到对应端/模块的小节，先确认你理解的现状与文档一致。
2. **文档没有或与线上不符**：说明文档滞后。以线上实况为准开发，**同时在交付前把本文档对应小节改对**（规矩 291 的回填义务）。
3. **新增功能**：先在本文档写清「属于哪个端、入口在哪、动哪些表、与哪些既有链路相交」，拿到用户确认后再写代码。
4. **每次改动**：在 §13 维护记录追加一行（日期 + 端/模块 + 一句话）。
5. 本文不记录踩坑细节（去 `踩坑日志.md`）、不记录任务状态（去工作面板）、不记录过程性结论（去共享记忆）。

---

## 1. 产品总览

**LensCabin（镜舱）**：面向眼镜行业的全链路新零售 SaaS 平台，「总部 + 门店」二级架构。

| 大类 | 端 | 载体 | 用户 |
|---|---|---|---|
| C 端 | PC 官网商城 | lenscabin.com 纯静态站 | 消费者 |
| C 端 | 微信小程序 | lenscabin-miniapp（wx9f54c7127b829f57） | 消费者/会员 |
| C 端 | 试镜舱（iPad 线下机） | tryon.html + 小程序码扫码 | 到店顾客 |
| B 端 | 店员端 App | `_app_v2/`（WebView 混合 APK） | 门店店员 |
| B 端 | 商家后台（门店 ERP） | mod-merchant :8090 | 门店店长/店员 |
| B 端 | SaaS 总后台 | mod-admin :8089 | 平台运营 |
| AI | AI 工作台（GEO 内容平台） | /merchant/ai/* 9 tab | 商家 |
| AI | 数字员工 / Agent 平台 | merchant 内 + /opt/agentp 数据面 | 商家/平台 |
| 旁路 | 微信营销 Agent | /opt/wx-agent（PC 微信虚拟机） | 系统 |

### 1.1 产品红线（改设计前先对红线）

1. **内容分发模块纯分发**：生产→审核→发布→回流。**商业化整套不做**——点数/流量包/购买/充值/续费/额度等字样在分发语境禁用。平台只保留 6 个：抖音/快手/小红书/B站/头条号/视频号；走官方 OAuth + Agent，不做蚁小二本地客户端与爬虫授权通道。
2. **token 商业化（AI 试戴 + GEO）照常**：复用 `lc_store_quota_model`，`agent_type=GEO`，SaaS 直销，合同收款走线下；套餐 A/B/C 只是档位标记。
3. **扣费必须原子 UPDATE**（`balance >= ?`，影响 0 行即拒绝，不许负余额）。
4. **GEO 口径**：提及率/推荐率必须标「API 口径采样值」，不承诺必被推荐。
5. **业务 A（知遇会员 297 模式）**：只奖励直推、无间推；对外文案以 `297模式完整落地执行方案.docx` 原文为准；「279 模式」代号不对外展示。
6. **Feature Flag 提审默认态**（规矩 7）：`feature_ai_tryon` 等开关提审期间必须 false，用户明确确认后才远程开启。

---

## 2. 技术栈与代码模块

- **后端**：Java 17 + Spring Boot + JPA + Thymeleaf（GEO 模块例外：JdbcTemplate，**禁止建 JPA 实体**，防 ddl-auto 反向改表）
- **前端**：Thymeleaf 片段 + Bootstrap 5.3.3 + Chart.js + Font Awesome 5；C 端纯静态 HTML/CSS
- **数据库**：生产 MySQL 5.7.44 @127.0.0.1:3306，库 `lenscabin_com`（**205 张 lc_ 表**；无 REGEXP_REPLACE / 无 ADD COLUMN IF NOT EXISTS，写 DDL 要兼容）
- **AI 网关**：OmniRoute（`ai.omniroute.*` 配置族，实际直连火山方舟 ark.cn-beijing.volces.com）/ 智云聚合 aigw.telecomjs.com（`geo.provider.active` 二选一互斥）
- **构建**：本机 JDK17（D:\devtools\jdk-17.0.20.1+1）+ Maven 3.9.16（D:\devtools\apache-maven-3.9.16，阿里云镜像），`mvn -o -Pprod -DskipTests -pl <模块> -am package`

```
lenscabin-platform/
├── mod-common/        共享 entity + repository
├── mod-saas-core/     Service 层（ModelRouterService / HuoshanTryonService / MediaProcessor 等）
├── mod-site-api/      REST API（C 端三端共用，:8081，44 模板类 44/44 与生产等价）
├── mod-site-frontend/ 消费者商城（★已从生产消失，别再引用）
├── mod-admin/         SaaS 总后台（:8089，171 模板）
├── mod-merchant/      商家后台（:8090，149 模板；fat jar 会遮蔽 mod-ai-agent 同名模板）
├── mod-data-init/     数据初始化
├── lenscabin-miniapp/ 微信小程序（25 页）
├── douyin-miniapp/    抖音小程序（预留）
├── _app_v2/           店员端 App（WebView 壳 + 15 HTML 页）
└── db/                schema 与增量 SQL
```

**模板归属铁律（规矩 281）**：比对/改模板先定「生效树」。AI 相关 4 页在 mod-ai-agent 有一份 10-02 旧版，会被 fat jar 里 mod-merchant 版覆盖——以 mod-merchant 模板树为唯一基线。

---

## 3. 生产拓扑（2026-11-04 换机后全量实测校准，替代一切旧拓扑描述）

```text
用户浏览器 ── HTTPS 443 ──▶ nginx（宝塔 /www/server/panel/vhost/nginx/lenscabin.com.conf）
   ├── /            → root /www/wwwroot/lenscabin.com   （PC 静态站：index/tryon/shop/review 等 18+ 页）
   ├── /api/        → 127.0.0.1:8081  lenscabin-api      (mod-site-api.jar)
   ├── /admin/      → 127.0.0.1:8089  lenscabin-admin    (mod-admin.jar)
   ├── /merchant/   → 127.0.0.1:8090  lenscabin-merchant (mod-merchant.jar)
   └── noVNC        → 127.0.0.1:6095  scan-novnc → x11vnc:5955 / Xvfb :55（平台扫码专用）

旁路：lenscabin-tryon 8092（2026-07-15 演示版，已收为仅本机监听，别当现役依赖）
      /opt/agentp  docker compose（pg + gw，Agent 平台数据面，2026-11-02 上线）
      /opt/wx-agent/wx_agent.py（微信营销 Agent，DISPLAY=:99，非 Java 服务）
      /opt/lenscabin-ai-publisher/scan_bind.py（平台扫码绑定，Playwright）
      MySQL 5.7.44 @127.0.0.1:3306 库 lenscabin_com（205 表），凭据 /root/.my.cnf
外部：omniroute lingdie.com:20128（401=在线）；NAS git 裸库 192.168.31.228
```

- **已消失的节点（禁止照旧文档找）**：mod-site-frontend 8080、systemd 名 lenscabin-store/saas/factory、SSH 5366、密码登录、/opt/lenscabin/logs/merchant.log。
- **四服务 systemd**（Restart=always）：8081 site-api / 8089 admin / 8090 merchant / 8092 tryon。应用日志统一 `/opt/lenscabin/logs/lenscabin-<服务>/spring.log`（按天 .gz 轮转）；merchant 的 `logs/` 这层不能漏。
- **接入**：`ssh tycloud`（config 已配 8036 + tycloud-deploy.key + IdentitiesOnly，**禁显式 -i**，规矩 240）；scp 不可用 → `ssh tycloud "cat > /tmp/x" < 本地`；宝塔 5368 本机不通（云安全组拦）。
- **上线判定**：「线上跑的是哪个版本」只能看 jar mtime + 模板 md5 + class 清单三件（规矩 280）；发版比对按规矩 282/285 条目级 CRC + 方法级字节码下钻。

---

## 4. 各端设计详述

### 4.1 PC 官网（lenscabin.com，纯静态）

- **性质**：nginx `location /` 直出 `/www/wwwroot/lenscabin.com`，`/api/` 反代 8081，`/uploads/` alias。**改 HTML 即上线、无需编译**（改前必备份原文件）。
- **页面**：index / products / product / cart / checkout / orders / order / member / login / addresses / profile / after-sale / shop / tryon / brand-story / discover / new-launch / fission / fission-member（`_pc_prod/` 有全量副本）。
- **数据接口**：`GET /api/v1/glasses/frames`（FRAME/LENS/FINISHED/CARE 四类）；首单优惠一套配置管三端（小程序/PC/门店手动开单）。
- **已知线上遗留**：after-sale.html 静态文案乱码（语义=全部/待审核/处理中/已完成/已拒绝，待修）；shop.html 空态；order.html 纯 JS 渲染。

### 4.2 微信小程序（lenscabin-miniapp，25 页）

- **页面**：index / products / detail / cart / checkout→order / orders / order-detail / member / login / user / address / addresses / favorite / coupon / points / wallet-detail / refund / help / customer-service / fission / zhiyu-promo / scan-tryon / tryon / tryon-record / kiosk-confirm / wx-auth。
- **登录**：wx.login 换 openid → token；**昵称三级**：后台 name → 微信 nickname → `LensCabin会员+尾号`；登录不得用微信昵称覆盖 name。
- **授权陷阱**：开放能力「静默失效」故障树见知识图谱（getPhoneNumber/隐私协议/token 双获取方式）；kiosk-confirm 页是被扫码登录依赖的外部契约，删改必须同步后端 `KioskSessionService.PAGE_CONFIRM` 常量并 check_path=true 自检（规矩 241）。当前 1.0.99 待 mp 提审。
- **分享封面**：utils/share-cover.js 读 `GET /api/v1/store/share-config`，10 分钟缓存，只认 https 网络图。
- **上传链路**：本机打 tgz（排除 node_modules）→ 生产 `server_upload_run.py`（Windows venv 在 Scripts/）→ UPLOAD_OK ≠ 生效，需用户 mp 后台提审。

### 4.3 店员端 App（_app_v2/）

- **结构**：WebView 混合 APK；**静态页与接口分属两个世界**——改 `_app_v2/*.html` 需重打 APK，改 `/merchant/api/app/*` 后端只需发 jar。
- **页面**：login / todo / orders / order / processing / ship / records / refunds / fission / me / change-password / chat（AI 开单助手）等 15 页；八页已按设计稿重做（69/69 验收）。
- **核心链路**：订单状态机（`lc_spectacle_order` 双字段并行）＋ 顾客检索（会员识别三端统一单输入框判据）＋ AI 开单助手（拍照识别 /merchant/api/app/ai/* → 两段式确认 → 券核销/余额扣款/组合支付）。
- **多模态约束**：图片地址必须绝对 URL——服务端出口 `normalizeImageUrls()`（基址 `ai.image.public_base`，缺省 https://lenscabin.com）兜底，**不许依赖客户端自觉拼 origin**；禁止 base64 整图入库（prescription_image varchar(500)）。

### 4.4 试镜舱（iPad 线下机）

- **页面**：生产站点根 `tryon.html`（kiosk 登录二维码 / 拍照试戴 / 参数弹窗三端共享 / 闲置 5 分钟自动退出，时长后台可配）。
- **API**：GET /api/v1/kiosk/session（生成小程序码+16 位 sessionId）→ GET /api/v1/kiosk/session/{id}（轮询 CONFIRMED）→ POST …/confirm（code 换 openid+userToken）。
- **试戴参数**：GET /api/v1/store/tryon-options（gender/age/type），Admin POST /admin/store/tryon-options/save 配置。
- **AI 试戴**：site-api 调 `HuoshanTryonService`（火山/智云 images/generations，Doubao-seedream-4.5 主块），**成功才扣费**（删前置扣费），`tryon.standby.enabled=false` 时恒走主（规矩 288 灰度等价）；备块可用性独立门禁（volc.tryon.ark.enabled + 真 key）。
- **S2 候选梯队（2026-11-05 上线）**：`TryonCandidateLadder` 读 `tryon.candidates.json`（B2 键）+ keyRef 解引用 `tryon.zy.candN.key`；只收 `enabled && verified` 候选，智云块内按 rank 顺序尝试（超时/5xx/429/404/401 试下一候选，欠费即停不跨钱包，门店额度不足即停）；梯队空/解析失败回落单模型路径（零行为变化）。当前梯队：4.5（主）→ 4.0 → 5.0-pro-0724。qwen-image-2.0-pro 已接入（2026-11-05）：Candidate 增 protocol 字段（缺省 ark），qwen_chat 走 tryOnZyQwenChat 适配器（chat 式 input.messages，响应取 output.choices[0].message.content[].image）；梯队伍 rank4，verified=false 待聚合 key 充值后双图实测转正。
- **SaaS 配置页（admin :8089 `/admin/saas/config`）**：「试戴主备治理」卡含主块候选梯队只读表 + `tryon.candidates.json` 可编辑行 + 候选 key 凭证行；脱敏词表含裸 `.key` 后缀与 `geo.provider.list`（坑 #208）。

### 4.5 商家后台（mod-merchant，:8090，149 模板）

- **结构**：门店 ERP（dashboard / 商品 / 库存 / 订单 / 会员 / 营销：coupon、flash-sale、group-buy / 财务 finance / fission / 门店装修 decorations / 员工 guide-* / 微信配置）＋ AI 工作台 `/merchant/ai/*`。
- **AI 工作台 9 tab**（pipeline.html 承载）：pipeline 五列流水线 / monitor 效果监测 / automation 自动化 / config 配置（3 tab）/ distribute 分发 / launch 投放 / member 成员 / agent-workbench 数字员工中心 / GEO `/merchant/ai/geo`。
- **全宽约束**：merchant.css 全局 `body{display:flex}` → AI 页面最外层 div 必须 `style="flex:1;..."`，否则内容收缩。
- **微信营销 Agent 前端**：pipeline.html?tab=workbench（账号卡片接管开关 + Agent 日志 + 批量群发）；后端 `/merchant/api/wx/*`，数据 `lc_wx_agent_account` / `lc_wx_agent_log`。

### 4.6 SaaS 总后台（mod-admin，:8089，171 模板）

- **职责**：平台运营 / SaaS 配置 `lc_saas_config`（ai.* 全族键，改前先 SELECT 别自造键）/ 门店管理 / 充值审核 / 微信支付回调（/api/wechat-pay/* 走 8089）/ 试戴参数 / AI 模型供应商二选一 / 试戴主备治理结构化卡 / 数据面控制台。
- **secret 掩码**：ConfigUpsertPolicy 静态块关键词并集（secret_key/api_key/password/private_key/token/mch_id 等），掩码值不得当真值回写。

### 4.7 REST API（mod-site-api，:8081）

- **服务对象**：PC 官网 + 小程序 + 试镜舱三端共用；`/api/v1/*`。
- **关键链路**：认证 token 签发/校验（G3）、注册（username+phone 双唯一）、会员体系（注册带 storeId upsert lc_store_member）、商品/订单/支付、kiosk 会话、门店装修/分享、feature-flags、AI 试戴（试戴扣费链路：HuoshanTryonService 成功才 deductStoreQuota）。
- **C 端 token**：签名三端通用，静默失效陷阱见踩坑日志。

### 4.8 AI 能力体系（跨端）

- **GEO**：入口 /merchant/ai/geo，`MerchantGeoController`（JdbcTemplate，视图名 `ai/geo-xxx`，片段 `~{ai/geo-frag :: ...}`）。巡检链路：Java 单线程池串行 → Python geo_probe.py → 原子扣费 → 回写批次；11 张 `lc_geo_*` 表。硬坑七条见工作记忆（无 deleted 列 / agent_type 蛇形 / tryon_count 必给 0 / ROW_COUNT 同连接 / competitor 名单前置 / 时间先 String 再截位 / 提及率 0% 是真实结论）。
- **内容流水线**：`lc_ai_content_pipeline`（表名铁律，lc_content_pipeline 不存在）；五列工作流；定时发布 ContentPipelineService.setSchedule + PipelinePublishScheduler 每分钟扫描；步骤级时间戳已上线（平均生产时长真源）。
- **数字员工**：`lc_agent_task`（定义行 SCHEDULED/PAUSED/RUNNING，执行行 COMPLETED/FAILED，title 前缀 [立即执行]；SQL 不按门店过滤）；五岗位数据源坐标；成本口径 production n=2 单 run ¥0.21~0.31，**静态成本模型是上界（高估 7.7×），n≥20 才谈改造**。
- **模型路由**：`ModelRouterService`（mod-saas-core）；`thinking:disabled` 只对 doubao-seed* 生效；MiniMax 通道不可并发（poolSize=1，串行 + max_tokens=512）；多模态 `chatCompletionWithImages` 必须回填 resultContent。
- **AI 主备治理**：Governor 接管试戴选路（site-api），状态 PRIMARY/STANDBY、切备门与回切门独立方法（规矩 287）；候选梯队按规矩 290 登记（区分「不存在」与「未授权」）。

### 4.9 旁路系统

- **微信营销 Agent**：/opt/wx-agent/wx_agent.py，店内 Windows 虚拟机 + PC 微信真实客户端，RapidOCR，MiniMax 知识库回复，业务外 NEED_HUMAN；noVNC :99 隔离于扫码 :55。
- **Agent 平台数据面**：/opt/agentp docker compose（pg + gw）；网关四道闸（票验签/双账本/并发许可/熔断），HTTP 唯一出口；计费按上游真实 usage 全额；离线配额票双账本，sync online。
- **平台扫码绑定**：/opt/lenscabin-ai-publisher/scan_bind.py（Playwright 有头，`--no-zygote` 全局默认）；平台清单唯一数据源 `_platform_catalog.json`（`scan:false` 置灰），**禁止另建第二份平台清单**。

---

## 5. 支付 / 额度 / 记账铁律

1. **额度双账本**（QUOTA-LEDGER-001）：balance（余额）与台账（收支流水）恒等式是钱链路的判据；**钱相关断言必须四方对齐**（规矩 239）：balance 减少量 = total_consumed 增量 = 流水 model_tokens 增量 = 笔记账值，同事务窗口取。`updated_at`/守恒式/binlog 都是伪证据（JPQL 批量 UPDATE 不触发 @PreUpdate）。
2. **充值到账**：门店创建充值单 PENDING → 微信回调 POST saas.lenscabin.com/api/wechat-pay/callback → admin 8089 WechatPayCallbackController（LC 前缀分支 + PAID 幂等）→ balance+tryon_count。
3. **退款**：lc_store_refund.order_id 一律走 resolveSpectacleOrder（先 spectacle 按 id，空则 lc_order 反查 orderNo）；订单不存在必须 ERROR+flash，不许静默。
4. **试戴扣费**：成功才扣（STORE_TRYON 单条）；GEO 巡检原子扣费失败不调用。
5. **微信支付 v2 对账**：清挂账/验真单工具链见知识图谱 2026-10-27 节。

---

## 6. 设计系统 token（跨端统一，2026-10-22 定）

### 6.1 C 端（PC 官网与小程序共用）

- **色彩**：底 `--bg:#f8f7f5` · 墨 `--ink:#1a1a1a` · **单一强调 `#b3322a`**（只用于价格/促销标签/关键 CTA）；历史杂色 #c0392b #e94560 #c9a227 #f59e0b #e8c87a #b8860b 已收敛为 0；`#c8a95a` 香槟金仅保留 tryon 试戴与 fission 知遇两个独立语境。
- **按钮档位**（高度/圆角/字号/字重）：大 48/14/14/650 · 标准 44/14/13.5/650 · 中 40/12/13/650 · 卡片 34/11/12/600 · 选项 34/11/12/600 · 小 28/9/12/650 · 超小 24/7/11/650。**新页面按钮只准从档位里挑**。
- **按钮配色 4 种**：主（墨底白字）/ 次（墨描边，与主同色）/ 强调（#b3322a，仅价格区促销付款）/ 白（深底上）。
- **控件**：描边 `--ctl:#d6d1c8`；分段选中必须带边框；chip 999px 是唯一允许的胶囊。
- **只改外观边界**：允许改圆角/字重/描边/hover；**禁止改 height/padding/margin/display/font-size/gap**；非按钮控件（搜索框/筛选/步进器/勾选框等）一律不动除非单独授权。
- **验收脚本**：`_audit_pc_btns.py` + `_cmp_css.py` + `_regress_pc.py`。

### 6.2 B 端（后台昼夜双主题，2026-10-23 上线）

- layout-v2.css（pv2）版式骨架；sidebar-std 侧边栏标准化（左右留白 8/8、行宽 213、`scrollbar-gutter:stable`，Firefox 兜底必须 `@supports not selector(::-webkit-scrollbar)`）；夜间对比度 44 项修正（焦点环昼 6.16:1 / 夜 4.13:1）。
- **审美负反馈 = 做减法**；深色头部图标纯白 > 描边盒；定宽图标显式 margin-right。
- 改模板交付必须给「渲染级」证据（规矩 289）：真实引擎渲染 + 生产 200 + 出现次数断言。

---

## 7. 数据库关键表速查（改前先 SELECT 确认，别自造）

| 域 | 表 | 备注 |
|---|---|---|
| 流水线 | lc_ai_content_pipeline | 唯一真名 |
| 任务 | lc_agent_task | 定义行+执行行共用，SQL 不按门店过滤 |
| 配置 | lc_saas_config | ai.api_key/ai.api_url/ai.omniroute.*/ai.video.*/ai.brand.*/ai.enabled.products |
| 发布台账 | lc_ai_publish_task | publish_status ∈ PUBLISHED/PARTIAL/FAILED/MANUAL/NO_PLATFORM |
| GEO | lc_geo_* 11 张 | 结果表无 deleted 列；competitor_hits 依赖 lc_geo_competitor 名单 |
| 额度 | lc_store_quota_model / lc_quota_consumption / lc_quota_topup / lc_store_quota_purchase | 双账本；purchase 无 updated_at |
| 试戴 | lc_tryon_record / lc_tryon_device | |
| 退款 | lc_store_refund | order_id 走 resolveSpectacleOrder |
| 订单 | lc_spectacle_order | 双字段状态机并行 |
| 会员 | lc_user / lc_store_member | phone UNIQUE |
| 分发 | lc_platform_account | 生产 schema 以 DESC 实测为准 |
| 微信 Agent | lc_wx_agent_account / lc_wx_agent_log | |
| 装修 | lc_store_decoration | layout_config 单 JSON 合并写入 |
| 调用日志 | lc_ai_call_log | request_body 只存前 500 字，定量信息前置 |

---

## 8. 部署与变更流程（含本文档闸门）

**标准顺序（任何变更）：**

```
① 找到本文档对应小节 → 不一致先回填文档（或标注「线上实况待回填」并立项）
② 设计改动点写进本文档对应端/模块小节 → 用户确认
③ bash scripts/pre-deploy-verify.sh（FAIL>0 不许动手；规矩 248）
④ 窗口：工作日 20:00-23:00（库变更 22:00-23:00），越窗需 APPROVED=1 + 批准人；一次只做一类变更
⑤ 编译（编译锁 %TEMP%\lenscabin_build.lock，用完必删）→ 传 /tmp → 类清单比对（unzip -l | awk … comm -13）→ 落位 → deploy_<服务>.sh
⑥ 新页面必须带会话 curl 一遍 HTTP 码（先 curl -c 登录，否则 302）
⑦ 收尾记账：踩坑日志 → 共享记忆 → 知识图谱 → 规矩文档（如有新规矩）→ git commit → GitHub+NAS 双推 → §13 维护记录 → task_board.json 置 done
```

**回填触发条件**（出现任一即必须回填本文档）：
- 新增/下线一个端、页面、接口、表；
- 生产拓扑变化（端口、域名、nginx location、服务增减）；
- 设计 token / 按钮规格 / 主题变更；
- 钱链路、扣费、状态机语义变化；
- 任何「以后必须怎么做」的新规矩（同步 `规矩文档.txt` 编号条目）。

---

## 9. 维护记录

| 日期 | 端/模块 | 变更 | 执行者 |
|---|---|---|---|
| 2026-11-05 | 全端 | 文档建立（基线：2026-11-04 生产拓扑校准 + git 实况） | workbuddy-agent |
| 2026-11-05 | site-api/admin | S2 候选梯队接读 + 配置页候选梯队可视化 + 配置页脱敏补漏（坑 #208）；api `5b2f0608`、admin `9e559add` | workbuddy-agent |
| 2026-11-05 | site-api/admin | qwen-image-2.0-pro 接入（protocol=qwen_chat 适配器，梯队伍 rank4）+ 欠费报文语义修复（坑 #209）；api `ba9c6b8c`、admin `63e0fbd4` | workbuddy-agent |
