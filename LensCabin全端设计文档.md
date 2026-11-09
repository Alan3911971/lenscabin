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

#### 4.3.1 全功能覆盖原则（2026-11-05 用户指令：门店后台所有功能都必须能在 App 里做到）

**总原则：门店后台 `merchant/layout.html` 的 10 组 57 个入口 = App 的功能下界，一项不许缺。** 缺口只能通过「承载形态降级」来解释，不能通过「不做」来解释。

**四种承载形态**（每个后台入口必须归入其一，并在 §4.3.2 矩阵中标注）：

| 形态 | 代号 | 含义 | 判定 |
|---|---|---|---|
| 原生 | **N** | 移动端一等公民，完整增删改查 | 高频、单手、现场场景 |
| 列表+轻编辑 | **L** | 列表与详情完整，编辑用简化表单 | 中频、字段多但可裁剪 |
| 只读看板 | **R** | 只展示数据/状态，写操作回 PC | 低频、强表格、需大屏比对 |
| 扫码/拍照专用 | **S** | 移动端独有形态，PC 反而做不好 | 盘点、入库、绑定、识别 |

**导航重排（5 槽：4 Tab + 中央 AI 凸起，2026-11-05 用户定稿）**：
1. **工作台** — 待办（含超时/待审批）、经营摘要（吸收「全渠道运营控制大屏」核心指标）、常用快捷、待办流；**右上角头像进入「我的」**
2. **商品** — 商品 / 套餐 / 品牌 / 分类 + 进销存（入库 / 出库 / 盘点 / 库存总览 / 待确认入库）。**第 2 位（用户要求上移）**
3. **AI（正中，凸起红色圆钮）** — 唯一 AI 入口，先进 Agent 选择器（§4.3.3）。**不占普通 Tab 位，视觉居中**
4. **单据** — 订单 / 加工 / 发货 / 退款 / 评论 五段过滤（同一列表骨架，不复制页面）
5. **经营** — 会员 / 导购 / 试戴 / 营销 / 财务 / 数字员工 / 装修 / 设置，二级分组宫格进入
6. **我的** — 不再是 Tab，改为工作台右上角头像进入的二级页。理由：「我的」里的门店/员工/设备/系统四类入口在「经营」宫格中已全覆盖，头像只承担个人账号（改密码、退出），避免底栏塞 6 个槽。

**为什么「我的」可以移出底栏**：底栏 6 个槽在 390px 宽度下每格 65px，图标+中文标签会挤到不可读。中央 AI 凸起钮是高频道入口（开单是店里最高频动作），值得占这一格；「我的」是低频身份页，头像更符合直觉。

**「全部功能」是覆盖承诺的兜底入口**：任何在 Tab 里没露出的入口，必须能在此目录中搜到并进入。新增后台功能时若未同步 App 目录，视为 §8 文档闸门不通过。

#### 4.3.3 AI 统一入口（2026-11-05 用户指令：AI 开单合并成 AI，用时选 Agent）

**入口合并**：原「AI 开单助手」不再作为独立入口存在，升级为**唯一 AI 入口**（工作台快捷第一格，icon 标 `AI`）。进入后先选 Agent，再开始对话。

**铁律：`AI`（使用）与 `数字员工`（管理）是两件事，不许合并成一个菜单。**
- **AI** = 会话面：选岗位 → 干活 → 出结果，是店员/店长日常用的。
- **数字员工** = 管理面：名册、上线状态、流水线、自动化任务、成员与额度，是管理者配置用的（对应后台 9 个入口）。

**Agent 清单以 `GET /merchant/api/app/digital-employee/roster` 为准（13 个，2026-11-05 实测）**：

| # | code | 名称 | 用户会用它做什么 | App 形态 |
|---|---|---|---|---|
| 1 | ORDER | 开单辅助 / 智能开单 | 拍处方单 → 生成预开单草稿 | 相机优先（S） |
| 2 | CHIEF | 总管家 | 一句话拆给专业同事并汇总 | 会话 |
| 3 | OPERATIONS | 智能运营官 | 经营诊断、异常归因 | 会话 |
| 4 | MARKETING | 营销推广 | 活动策划、文案 | 会话 |
| 5 | CONCIERGE | 会员关怀 | 按配镜周期找人、起草召回 | 会话（只起草不发送） |
| 6 | CONTENT | 内容创作 | 选题/脚本/成片（走流水线） | 会话 + 跳流水线 |
| 7 | GOODS | 进销存 | 补货建议、批次异常 | 会话 |
| 8 | SERVICE | 业务客服 | 退款/补偿话术与草案 | 会话 |
| 9 | DATA | 数据运营 | 问数，出图表 | 会话 + 图表卡 |
| 10 | TECH | 技术运维 | 数据一致性体检 | 会话（只体检不改数据） |
| 11 | GEO | GEO 巡检 | 提及率/推荐率巡检 | 参数卡 + 报告 |
| 12 | WECHAT | 微信营销 | 群发/朋友圈任务 | 会话 + 跳 Agent 面板 |
| 13 | QQ | QQ 营销 | 同上（QQ 通道） | 会话 |

**三条硬约束**：
1. **`realized=false` 的岗位必须置灰并标「未上线」，不许渲染成「运作中」**。上线判据仍是「能不能查到它自己的产出表」（见 §4.8），不是卡片画了没有。
2. **切换 Agent = 新建会话**，不在同一上下文里续聊。各岗位 system prompt 与工具边界不同（如 ORDER 禁止自动生成正式订单/收款/改价），串上下文会产生越权建议。
3. **AI 产出永远是草稿**：开单要人确认才成单，退款/补偿草案要人审，内容要人审才发。钱与发布两条链路不得由 Agent 直接落库。

**移动化裁剪边界**（允许降级，但必须在矩阵标注）：
- 复杂表格（多列排序/批量勾选 > 20 行）→ R，附「去电脑处理」跳转。
- 页面装修的拖拽排版 → 仅保留「模块排序 + 图片替换」，布局微调回 PC。
- 权限矩阵勾选 → 移动端只做「角色切换 + 权限只读查看」，编辑回 PC。
- 数据大屏 → 不镜像整屏，只取 6~8 个核心指标做「经营雷达」。

#### 4.3.4 AI 试戴顾客池（2026-11-05 用户指令：首页 AI 助手取消，改成 AI 试戴，里面是试戴顾客，点进去可以开单）

**入口变更**：工作台「常用」第一格由 ~~AI 助手~~ 改为 **AI 试戴**（icon 印章字 `戴`）。AI 会话入口不丢——它由底栏正中的凸起红钮承担（§4.3.1 第 3 槽），首页这一格让给业务价值更高的动作。

**为什么这一格值得占**：门店舱每天产生试戴记录，`lc_tryon_record.converted` 默认 `FALSE`，只有真正成交才被订单回写为 `TRUE`。**`converted=0` 的记录就是「试了没买」的顾客**——这是门店最贵的沉默资产，过去只能去 PC「试戴 › 会话记录」里翻表格找，手机上没有抓手。这一屏把它变成待办。

**判据（唯一）**：`store_id = 当前门店 AND converted = 0 AND created_at >= 近 30 天`。列表**只读**，App 不改 `converted`——它由订单创建链路回写，App 侧擅自置位会造成「已开单」假象与重复开单。

**字段映射（严禁虚构字段）**：

| 屏幕元素 | 来源 |
|---|---|
| 效果图缩略 | `result_image`（缺省时用 `snapshot_url`，都空则显示「无效果图」占位，**不显示他人图**） |
| 顾客 | `member_id` / `customer_id` → 会员姓名+等级；无会员则显示 `匿名顾客 · 舱 <device_sn 后四位>` |
| 试过的镜框 | `frame_name`；多条记录合并显示「+N」，点开看全部 |
| 试戴时间 | `created_at`（相对时间：`12 分钟前` / `昨天 15:20`） |
| 来源 | `device_type`：`CABIN` = 门店舱、`ONLINE` = 线上 |
| 脸型/推荐 | `face_shape` / `recommended_frames`（详情页展示，列表不占位） |
| 状态 | `converted`：0 = 未开单（印红点为待办），1 = 已开单（灰，可查订单） |

**卡片优先级**（一屏能看完，按此排序）：① 未开单且停留久（`created_at` 越早越靠前）② 未开单且今日 ③ 已开单（折叠在底部，仅作核对）。

**「开单」按钮的真实行为**：不是新开一个空白开单页，而是**带上下文进智能开单 Agent**——预置 `customer_id` + `frame_id/frame_name` + 试戴效果图，AI 只需补处方与价格。订单创建成功后由服务端回写 `converted=1`，列表实时移出待办区。

**三个不许**：
1. 不许在列表里直接「一键成单」——无处方、无价格确认的订单是钱链路事故（§5）。
2. 不许把已开单的顾客长期混在待办里制造虚假工作量。
3. 不许在 App 侧展示 `face_data`（面部数据仅舱内设备与 PC 端可见，手机屏为公共场合）。

**PC 对应入口**：试戴 › 会话记录（`tryon-sessions.html`，同名数据源），App 是它的移动待办视图，不是替代品。

#### 4.3.5 会员是开单的唯一起点（2026-11-06 用户指令：手动开单改成会员，在会员里面进行开单）

**入口变更**：工作台「常用」第二格由 ~~手动开单~~ 改为 **会员**（icon 印章字 `会`，进入会员列表）。**「手动开单」不再作为独立入口存在**，它下沉为会员详情页里的动作。

**为什么必须这么改**：开单必须挂在人身上。原来「手动开单」是一张空白表单，店员先挑商品再补顾客，实际操作中经常**顾客信息留空直接成单**——结果是无主订单：售后找不到人、复购算不出、召回发不出去、试戴记录的 `converted` 也无从回写。把开单收进会员链路后，「谁的单」在第一步就确定了。

**唯一开单链路**：
```
会员列表（搜索/筛选） → 会员详情（画像 + 处方历史 + 消费记录） → 开单表单（预填会员 + 上次处方 + 可用券） → 提交
```
第二入口是 §4.3.4 的试戴顾客卡（带顾客上下文进 AI 开单），两者互不重复：前者服务「老客到店」，后者服务「试了没买」。

**三条硬规则**：
1. **不存在「空白开单」**。任何开单动作都必须携带 `customer_id`；未建档顾客先走「新建会员」，一步不许省（对应试戴池的「建档开单」）。
2. **处方默认「按上次度数」**，一旦手改必须留痕（谁改的、改前值、改后值）——配镜事故里最常见的就是「度数被顺手改了没人知道」。
3. **开单不改变会员资历字段**。`total_orders / total_spent / last_order_at` 由订单支付成功链路回写（§5），开单页不预写、不估算。

**会员列表（数据源 `lc_customer_profile`，严禁虚构列）**：

| 屏幕元素 | 来源 |
|---|---|
| 姓名 | `real_name` → 缺省用 `nickname` → 再缺省「会员 + id 尾号」 |
| 等级徽章 | `member_level`（NORMAL/SILVER/GOLD…） |
| 手机号 | `phone`（中间四位打码） |
| 累计消费 / 到店 / 试戴 | `total_spent` / `total_orders` / `total_tryon_count` |
| 最后到店 | `last_visit_at`（相对时间：`3 天前`），缺省显示「未到店」 |
| 标签 | `tags` |
| 待跟进判据 | `last_visit_at` 超 12 个月，或 `last_order_at` 超配镜周期（近视 18 个月 / 老花 24 个月） |
| 生日筛选项 | `birthday`（`VARCHAR(50)`，取值格式不统一，只做「本月」比对，不做精确日期运算） |

**列表默认排序**：`last_visit_at DESC`（刚走的人排最前，店员还追得上）。四个筛选：全部 / 待跟进 / 本月生日 / 高价值（`total_spent` 降序）。搜索走单输入框，判据与三端统一（手机号全位或后四位 / 姓名 / 会员 id）。

**交互真实性要求（2026-11-06 用户报「待跟进、生日都点不进去」后补）**：四个筛选、搜索框、排序切换**必须真实改变列表数据**，不许只做选中态；待跟进与本月生日两条尤其不能只有标签好看——它们要给出**具体原因文案**（「镜片超期 7 个月」「17 个月未到店」「生日 11-18」），否则店员不知道该说什么。无匹配时显示空态并给下一步（换筛选 / 直接搜手机号），不许空白页。属坑 #221 同类：长得可点的东西必须真能点。

**会员详情的固定顺序**：头像与等级 → 三个数（累计消费 / 到店 / 余额）→ 基础资料 → 处方历史（按时间倒序，等宽 OD/OS）→ 消费记录 → 底部两个动作（`AI 识别开单` 次、`开单` 主）。处方历史里**最近一次高亮**并标注「可直接采用」。

#### 4.3.6 会员三段的 AI 归属：谁起草、谁发送、谁卖货（2026-11-06 用户指令：待跟进/生日/高价值要由 AI 主动跟进回访，生成今日祝福；并追问高价值的视频方案与责任岗位）

**先分清三件事**：会员列表的三个筛选不是同一类活。**待跟进和生日是「关系维护」，归 `CONCIERGE 会员关怀`；高价值是「经营动作」，归 `MARKETING 营销推广`**。把高价值也交给关怀岗，结果是给 64 个最值钱的客人发同一句「生日快乐」——既不打动也不成交，还消耗了最贵的那批关系。

**归属表（与生产 `DigitalEmployeeService.Profile` 及各岗工具装配一致，不得改口头说法）**：

| 场景 | 责任岗 | 它手上真实有的工具 | 产出形态 |
|---|---|---|---|
| 本月生日 → 今日祝福 | `CONCIERGE` 会员关怀 | `query_members` / `query_coupon` / `issue_coupon` | 逐人祝福草稿（含上次配镜与最近处方），**不发送** |
| 待跟进（超期未复查 / 镜片到期 / 只试未买） | `CONCIERGE` 会员关怀 | 同上 | 分档名单 + 逐人话术草稿，**不发送** |
| 高价值客群方案 | `MARKETING` 营销推广 | `segment_audience` / `draft_campaign` | 圈人结果 + 活动方案（含合规检查）+ **发送单** |
| 高价值客群的视频内容 | `CONTENT` 内容创作 | 走 `lc_ai_content_pipeline` 流水线 | 脚本 + 成片草稿，进审核才发布 |
| 微信 1v1 / 朋友圈投放执行 | `WECHAT` 微信营销 | 走 Agent 营销管理 | 排队发送、回执 |
| 谁在流失、为什么掉 | `OPERATIONS` 智能运营官 | `query_sales` / `query_inventory` / `query_members` / `query_coupon` | 归因结论（只分析，不写单） |

**「AI 主动」的边界（这条是硬闸门，不是没做完）**：生产上 `CONCIERGE` 刻意**不装配 `send_message` / `reach_out` / `wechat_mass`**——闸门靠「手上没这个工具」，不靠提示词。所以「主动跟进」= **主动把今天的祝福和回访全部起草好、排好序、摆到店员面前**，点发送这一步永远由人做。关怀误发打扰的是一个个具体的人且撤不回；营销误发才是流量问题，但营销的发送单同样要人确认。

**「自动」怎么落地**：`lc_agent_task` 定时定义行（`SCHEDULED`，每日 09:00）→ 跑 `CONCIERGE` → 产出落任务行 + App 待办徽标。店员进「会员 › 生日」看到的是「今日 1 位 / 本周 3 位，祝福已起草 4 条，均未发送」。**验收判据**：库里能查到该任务行、产出 JSON 里有逐人草稿；查不到就不许在界面上显示「已自动跟进」。

**高价值客群口径（可算、可配，不许拍脑袋）**：`total_spent ≥ 8000` 且近 12 个月订单 ≥ 2 单，阈值进 `lc_saas_config` 可调。预览里的「64 人」是示例量级，真值以 `lc_customer_profile` 聚合为准。

**为什么高价值不叫「祝福」而叫「方案」**：累计消费八千以上的人，缺的不是折扣也不是问候，是**被单独对待的证据**。对这类客群有一次算一次的有效动作只有三种：
1. **单品升级**——按他的历史处方指出「这副镜片已经用了 18 个月，你的度数没变，但膜层衰减了」；
2. **专属场次**——10 人小场验光夜，不对外，只发名单内；
3. **权益而非折扣**——免费复查、镜架终身调整、生日月双倍积分。

**高价值营销视频方案（竖版 15s，投视频号 + 企业微信 1v1，不做公域硬广）**：

| 段 | 时长 | 内容 | 为什么这么排 |
|---|---|---|---|
| 钩子 | 0–3s | 「你的镜片用了 18 个月，度数没变，但它已经该换了」 | 用他的真实周期说话，不用「限时特惠」——高价值客对促销免疫 |
| 证据 | 3–9s | 实拍：膜层检测仪下旧片划痕 / 新片透光对比；口播报出「右 -3.25 / 左 -3.00」 | 只有他本人的数据能证明「这是对我说的」，不是群发 |
| 专属 | 9–15s | 金卡专属：免费复查 + 新片 8 折 + 生日月礼包，凭会员码到店 | 权益落成到店动作，可核销、可归因 |

- **分发**：视频号（仅粉丝可见）+ 企业微信 1v1 定向（64 人分 4 批，避开同一时段）；**不做群发、不投公域信息流**——公域会把「专属」打成「广告」。
- **衡量**：不看播放量，看**到店复查预约数 / 核销率**。高价值客群的分母只有 64，播放量毫无意义。
- **合规与口径**：素材必须人审后才发（§5 内容分发铁律）；不出现顾客正脸（肖像授权另签）；不写「保证提升视力」；GEO/内容口径一律不承诺「必被推荐」。
- **成本**：一条 15s 竖版按流水线现价出，不进 GEO 预算；发送单与活动核销走 `MARKETING` 的 `draft_campaign`，不在关怀岗重复建单。

#### 4.3.7 内容发布与「视频 → 到店」的归因口径（2026-11-06 用户指令：首页缺内容发布、视频发布转换到店）

**首页承载**：经营雷达「内容发布」格 + 新分组「内容与到店」四条入口（发布台账 / 失败与账号掉线 / 内容带来到店 / 内容流水线），全部通向 `s-publish` 屏。

**发布台账（数据源 `lc_ai_publish_task`，只显示表里真有的列）**：

| 屏幕元素 | 来源 |
|---|---|
| 标题 / 正文 | `title` / `description` |
| 平台 / 账号 | `platform`（抖音/快手/小红书/哔哩哔哩/头条号/视频号）/ `account_name` |
| 状态 | `status`：PENDING 排队 / UPLOADED 已上传 / AWAIT_CONFIRM 待确认 / PUBLISHED 已发布 / FAILED 失败 / SKIPPED 已跳过 |
| 失败原因 | `result` 原样印在卡上（403 额度不足 / 账号掉线需重扫码 / 上传超时） |
| 重发 | 与后台 `/publish-task/{id}/retry` 同语义：status 置回 PENDING 等 ai-publisher 扫描 |

**待确认（AWAIT_CONFIRM）不能省**：agent 填完表后必须有人点「确认发布」——这一步是内容分发的最后一道闸，App 里按钮直接写在卡上。

**视频直接播放（2026-11-06 用户指令：能看到发到哪些平台、哪些内容、视频是什么、可以直接播放）**：

- `video_url` 是视频的**永久链接**（`ContentPipelineService.persistVideo` 落到门店目录 `/ai/videos/<storeId>/<yyyyMMdd>/<md5>.mp4`），与发布状态无关——所以每张卡（除已跳过）都有「看视频」主按钮，**头条 403 失败的那条照样能播**：店员先看内容再决定重不重发。
- 播放器内嵌在卡里、默认收起：点击展开并自动播放，收起即暂停；卡内同时给正文（`description`）摘要。
- **「这条内容发到了」按 `task_id` 聚合**：一次分发 = 同一 `task_id` 的多行（每平台一行），展开时列出各平台 + 红绿黄状态点（已发布绿 / 失败红 / 等待琥珀）。这是「发布到哪些平台」的真实口径——数据模型里本来就是一个任务多平台多行。
- 卡片副行带 `task_id`（如 TP-1108），店员报问题时说得清是哪一条。
- 预览用公网示例视频占位并明示「真机直接播 video_url」；播放/互动数据仍未接，继续不编数字。

**平台播放/互动数据：不画曲线**。抖音/视频号侧的播放、点赞没有接口回填，台账屏一律不显示；点「看平台数据」明确提示「需接口回填，当前未接」。编一个好看的播放量比没有数据危害大得多。

**「视频 → 到店」的诚实分层**：

| 层级 | 现状 | 口径 |
|---|---|---|
| 渠道级（线上 vs 门店） | ✅ 可算 | `lc_spectacle_order.channel_type` 只有 STORE / ONLINE 两种值；屏上显示线上单量、金额、占比 |
| 平台级（抖音/视频号…） | ❌ 未接入 | `channel_type` 不含平台维度，`channel_name` 无写入链路 |
| 内容级（哪条视频） | ❌ 未接入 | 需要：① `lc_ai_publish_task.landing_code`（每条内容一个门店活码/短链）② 扫码建档写 `lc_store_member.source_content_id`、开单继承 |

**缺口直接写在屏上**（虚线卡片「缺 2 个字段」），不编内容级数字。补齐两个字段后，本屏自动升级为「每条内容：活码扫码数 → 建档数 → 开单数 → 金额」四级漏斗，无需改 UI 结构。

#### 4.3.8 收款与扫码盘点（2026-11-06 用户指令：收款和扫码盘点没法用）

用户反馈时两者的真实状态：首页「常用」四格里**扫码盘点和收款没有 data-go，点了没反应**（坑 #221 同类：装饰性按钮）；且全 App 没有收款屏，扫码盘点屏是静态摆拍。

**收款（新屏 `s-charge`）——四种支付方式是四条不同的真实链路，不合并成一种假象**：

| 方式 | 后端真相 | App 呈现 |
|---|---|---|
| 微信 WECHAT | `POST /merchant/api/pay/native` 建单并返回 `codeUrl`（PaymentRecord），回调 `/pay/wechat/notify`，前端轮询 `/merchant/api/pay/status?orderId=` 直到 `paid=true` | 生成付款码 → 「等待顾客扫码」→ 确认到账 |
| 支付宝 ALIPAY | **本机无下单接口**（后端只接了微信 native） | 提示「让顾客扫店里收款码」，按钮写**「确认已到账」**，不写「发起支付」 |
| 现金 CASH | 无接口，店员确认 | 实收输入 + **找零自动算**，实收 < 应收时拦截 |
| 刷卡 CARD | 无接口，POS 侧完成 | 「POS 刷 ¥xxx，出小票后确认」 |

- 金额来源：从待收款单带入（复用单据数据）或手输；取消收款**清空金额**，不留下半截状态。
- 收款落点是一张订单（`lc_spectacle_order`，status=PAID + payTime），不是独立交易；成功后摊开单号/金额/方式/时间/经手，收据块直接可核对。
- 余额抵扣（BALANCE）不在此屏——开单时走余额校验那条路（`OrderService` 同款语义）。

**扫码盘点（重写 `s-scan`）——数据驱动，账面 vs 实盘**：

- 账面数取 `merchant_product.stock`；顶部输入框就是**扫码枪通道**（扫码枪=键盘，回车录入），支持整码 / 后 6 位 / 品名模糊匹配；扫不进的条码提示「盘盈要先建商品」，不静默吞掉。
- 每行实盘数 − / + 即改，差异（盘亏红 / 盘盈琥珀）即时汇总；「再扫一件」从货架账面里取下一件，货架可切换（3 / 2 / 1 号）。
- **差异必须选原因才能提交**（破损/报损/借出未还/待查），未选时高亮缺项并滚动定位。
- 诚实口径（纠正此前预览里「与后台同一套校验」的假话）：后端 `Stocktake` 只有 `notes` 一个自由文本字段，**没有 reason 列**；原因拼进 notes（「盘亏 1 · 破损」）。该校验只在 App 端，PC 端不拦。
- 提交生成 `STK + 时间戳` 单号（与 `MerchantStocktakeController.save` 同构），状态 DRAFT，PC 端 `/merchant/inventory/stocktakes` 可见；提交后锁定，改单回 PC。
- **入库 / 出库不做假入口**：后端入库要供应商/数量/批次、出库要绑加工单，App 这版没做——这两处改为点击提示「走 PC 端」，不再把人骗到盘点屏。

**坑 #221 复发记录**：首页「常用」四格中两个按钮无 data-go，与装饰性返回箭头同类。以后凡新增按钮必须带行为（跳转 / 提交 / 明确的「未做」提示），不许有第三种「点了没反应」。

#### 4.3.9 内容流水线（2026-11-06 用户指令：进入内容流水线后的内容也要能看到）

此前 App 里「内容流水线」入口全部指向 AI 中心占位。本节按生产真源 `lc_ai_content_pipeline` 做实（形态 L：列表 + 任务详情）。

**五步语义（与 PC 端 pipeline.html 完全一致）**：① 选题 → ② 爆款标题 → ③ 种草正文 → ④ 视频脚本 → ⑤ 发布建议。每步真源字段：`stepN_output`（产出全文）/ `stepN_status` / `stepN_review_note`（审核备注）/ `stepN_started_at` / `stepN_completed_at`。

**逐步审核（mode=STEP_REVIEW）**：每步 AI 产出 → 人工四选一：审核通过（放行下一步自动开跑）/ 驳回（必须留 review_note）/ 重新生成 / 人工改写。App 详情页把当前步的产出全文 + 审核按钮直接给出来，店长在手机上就能审，不必回 PC。

**facts 溯源三态（facts_audit，只提示不阻断）**：step2/3 产出由 FactAuditService 核验——有据（matched，绿）/ 无来源（unsourced，琥珀）/ 与商品不符（contradicted，红）。核验结果只是审核参考，是否发布由人判断；开关关闭或无记录时不显示。

**视频独立于步骤**：`video_status`（NONE / 生成中 / SUCCESS / FAILED）+ `video_url`（persistVideo 落盘的永久链接）。视频步通过与否和视频生成状态是两条线：脚本审过了视频可能还在生成；视频成了脚本也可能被驳回。详情页视频步给「看视频」（复用发布台账同款内联播放器）。

**发布状态与两道闸（2026-11-06 08:30 按 finalApprove 源码更正，原表述「第⑤步通过→已派发发布器」是错的）**：

- **第 ⑤ 步通过 ≠ 派发**。步骤审核（STEP_REVIEW）和最终审核（`ContentPipelineService.finalApprove`）是**两道独立的闸**：五步全过后任务只是「可发布」（status=COMPLETED），必须再由人点「最终审核并发布」才会逐「平台×账号」建 `lc_ai_publish_task` 台账并置 `publish_status=DISPATCHED`。
- **publish_status**：DRAFT / DISPATCHED（已派发发布器，唯一由 finalApprove 写入）/ PUBLISHED / PARTIAL / FAILED（发布器 sync_pipeline 回填，**只有真发出去才 PUBLISHED，只升不退**）。
- **没绑账号的平台**：落一条台账并**直接标 FAILED**（result=「该平台未绑定个人账号，跳过发布」），**不留 PENDING**——发布器会去捡 PENDING，捡到没账号的任务只会产生无意义失败。
- **发布正文消费的是 step3_output**（种草正文），不是 final_content（=step5_output 发布建议）——评分与预览取文都以 step3 为准（规矩 256：评「下游真正消费的字段」）。

**App 列表排序**：PC 是五列看板，手机改单列「待办流」——按需要人动作的顺序排（待审核在前、生成中其次、已驳回、已完成）；每卡显示五步迷你进度 + 当前卡点步 + 「去审核」主按钮。

#### 4.3.10 AI 数字员工创作闭环全景（2026-11-06 用户指令：读五件套搞清闭环再搞）

依据：规矩 51/244/250~267/276~278、知识图谱「AI 数字员工中心」「发布链路（2026-10-10 统一）」、共享记忆「放行台上线」「视频线真实检测 T7」、`ContentPipelineService.finalApprove`/`AgentTaskRunService` 源码。

```
① 起点（选题）        ② 五步逐步审核            ③ 放行台（评分+签字）      ④ 最终审核→发布          ⑤ 回流
自动化任务 lc_agent_task  lc_ai_content_pipeline    /merchant/ai/release       finalApprove              发布台账回填
定时 Scheduler / 手动    选题→标题→正文→脚本→      内容线 step3 评分          逐平台×账号建台账         内容监测（渠道级）
「立即执行」             发布建议                  视频线 时长/字幕评分        PENDING→DISPATCHED        到店归因 channel_type
= 1 次大模型调用         每步人工通过/驳回/重生成    人能拍板的才进队列         ai-publisher 轮询         （内容级缺活码）
FINAL_REVIEW 禁用        每步独立判定(规矩266)      签字落库≠发出(规矩254)     sync_pipeline 回填
```

**各环节的硬规矩（App 必须照实呈现）**：

| 环节 | 规矩 | App 呈现 |
|---|---|---|
| 起点 | 规矩 51：**FINAL_REVIEW 禁用**（一次跑完 5 步+视频+多平台发布，费用与内容风险不可控）；一次执行 = 1 次大模型调用，只跑第 1 步选题 | 流水线屏说明「任务从哪来」；自动化任务管理在 PC，App 不假装 |
| 步骤审核 | 规矩 266（坑 #160）：**每步独立判定**，第 N 步合格 ≠ N+1 步合格；补一步用只补这一步的接口（坑 #154：`clearStepsFrom` 会清掉已通过的后续步骤） | 详情五步竖轨各带自己的状态与动作，通过/驳回只影响当前步 |
| 视频线 | 与步骤独立（video_status）；AutoHeal：视频失败回填 final_content 退回 COMPLETED 让人只发图文；探测失败降级「未检测」绝不写成「无字幕」（规矩 259/260） | 视频生成中/失败/成功三态独立于步骤审核展示 |
| 放行台 | 规矩 253：只摆「人能拍板」的条目，排除的（已发布/平台不支持）**计数+写原因，不许静默丢**；规矩 254：**签字≠发出**，放行要带证据（score/grade）、驳回要带理由 | 新增放行台屏：排除计数三格 + 人队列（内容/视频/发货三线）+ 放行/驳回落库说明 |
| 最终审核 | finalApprove：逐平台×账号建台账 PENDING；没绑账号→FAILED；publish_status 只记 DISPATCHED，真发出去才由发布器回填 PUBLISHED | 详情「最终审核并发布」独立于步骤通过按钮；台账联动 |
| 回流 | 台账逐平台回填成功/失败；到店归因当前只有渠道级（§4.3.7），内容级缺活码字段 | 发布台账屏（已有）+ 明说监测缺口 |

#### 4.3.2 功能覆盖矩阵（10 组 / 57 项）

| 组 | # | 后台入口 | 形态 | App 落点 |
|---|---|---|---|---|
| 运营大屏 | 1 | 全渠道运营控制大屏 | R | 工作台·经营雷达 |
| 交易 | 2 | 订单管理 | N | 单据·订单 / 订单详情 |
| 交易 | 3 | 加工管理 | N | 单据·加工 / 加工台 |
| 交易 | 4 | 评论管理 | L | 单据·评论（列表+回复） |
| 交易 | 5 | 退款管理 | N | 单据·退款 / 售后审核 |
| 会员 | 6 | 会员数据 | N | 经营·会员 / 会员画像 |
| 导购 | 7 | 导购开单 | N | **AI 入口 → 智能开单**（§4.3.3，不再单独占快捷位） |
| 导购 | 8 | 导购业绩报表 | R | 经营·导购·业绩（排行+趋势） |
| 导购 | 9 | 导购佣金结算 | L | 经营·导购·佣金（列表+审批） |
| 试戴 | 10 | 试戴会话管理 | L | 经营·试戴·会话（列表+回放缩略） |
| 试戴 | 11 | 试戴记录统计 | R | 经营·试戴·统计 |
| 试戴 | 12 | 试戴屏保媒体 | N | 经营·试戴·屏保（拍照/相册直传） |
| 试戴 | 13 | 脸型推荐 | L | 经营·试戴·脸型（开关+只读参数） |
| 商品 | 14 | 商品列表 | N | 商品·列表（上下架/改价） |
| 商品 | 15 | 配镜套餐 | L | 商品·套餐 |
| 商品 | 16 | 品牌管理 | L | 商品·品牌 |
| 商品 | 17 | 分类管理 | L | 商品·分类 |
| 商品 | 18 | 入库管理 | S | 商品·入库（扫码建单） |
| 商品 | 19 | 出库管理 | S | 商品·出库（扫码出库） |
| 商品 | 20 | 盘点管理 | S | 商品·盘点（扫码盘点） |
| 商品 | 21 | 库存总览 | N | 商品·库存（含预警） |
| 商品 | 22 | 待确认入库 | N | 商品·待确认（批量确认） |
| 装修 | 23 | 店铺模板 | L | 经营·装修·模板（预览+应用） |
| 装修 | 24 | 页面装修 | L | 经营·装修·页面（模块排序+换图） |
| 装修 | 25 | 图片空间 | N | 经营·装修·图片（拍照直传） |
| 装修 | 26 | 店铺配置 | L | 经营·装修·配置 |
| 营销 | 27 | 营销概览 | R | 经营·营销·概览 |
| 营销 | 28 | 优惠券 | L | 经营·营销·优惠券 |
| 营销 | 29 | 优惠券记录 | R | 经营·营销·领用记录 |
| 营销 | 30 | 秒杀活动 | L | 经营·营销·秒杀（开关/改库存） |
| 营销 | 31 | 拼团活动 | L | 经营·营销·拼团 |
| 营销 | 32 | 拼团管理 | L | 经营·营销·团实例 |
| 营销 | 33 | 裂变 | L | 经营·营销·裂变 |
| 营销 | 34 | 多副折扣 | L | 经营·营销·多副折扣 |
| 营销 | 35 | 价格专区 | L | 经营·营销·价格专区 |
| 财务 | 36 | 财务概览 | R | 经营·财务·概览 |
| 财务 | 37 | 收费管理 | N | 经营·财务·收款（扫码收款） |
| 财务 | 38 | 财务对账 | R | 经营·财务·对账（差异高亮） |
| 财务 | 39 | 对账单 | L | 经营·财务·对账单 |
| 财务 | 40 | 提现管理 | L | 经营·财务·提现（申请+状态） |
| 财务 | 41 | 297分红结算 | R | 经营·财务·分红 |
| 数字员工 | 42 | AI 数字员工中心 | N | 经营·数字员工·首页 |
| 数字员工 | 43 | 内容创作流水线 | L | 数字员工·流水线（五列改待办流） |
| 数字员工 | 44 | 内容监测 | R | 数字员工·监测 |
| 数字员工 | 45 | 自动化任务 | N | 数字员工·自动化（开关/立即跑） |
| 数字员工 | 46 | 内容分发 | L | 数字员工·分发（台账+重发） |
| 数字员工 | 47 | 成员管理 | L | 数字员工·成员 |
| 数字员工 | 48 | GEO 巡检 | N | 数字员工·GEO（批次+扣费+报告） |
| 数字员工 | 49 | Agent 营销管理 | L | 数字员工·微信 Agent |
| 数字员工 | 50 | 员工微信绑定 | S | 数字员工·扫码绑定 |
| 设置 | 51 | 模型充值 | L | 我的·模型充值（套餐+支付） |
| 设置 | 52 | 门店与员工 | N | 我的·门店与员工 |
| 设置 | 53 | 角色权限管理 | R | 我的·角色（只读查看，编辑回 PC） |
| 设置 | 54 | 设备管理 | N | 我的·设备（绑定码/在线状态） |
| 设置 | 55 | 字典配置 | L | 我的·字典 |
| 设置 | 56 | 系统参数 | L | 我的·系统参数 |
| 设置 | 57 | 监控日志 | R | 我的·监控日志（检索+详情） |

**形态统计**：N 23 项 / L 21 项 / R 10 项 / S 3 项。**R 类 10 项全部带「去电脑处理」出口**，这是唯一允许的功能降级。

#### 4.3.11 数字员工六屏做实（2026-11-06 本轮，全部有生产真源）

s-ai 屏六个死入口（坑 #221 同款自环 `data-go="ai"`）全部改成真屏，逐屏真源与口径：

| 新屏 | 真源 | 关键口径 |
|---|---|---|
| `s-airoster` 名册 | `/merchant/api/ai/employee/roster`（生产实测 realized=10 pending=0 failed=2） | 岗位「在干活」由**能否查到自己的产出表**决定，查不到显未知绝不写死「运作中」；11 卡（10 realized + TECH 灰卡 realized=false）；点卡进对应 Agent 会话；每卡同时报「累计任务」与「产出」 |
| `s-aiconf` 配置 | `lc_saas_config` ai.* 键 | 品牌 ai.brand.* / 模型 / `ai.enabled.products` 可切换 / 提示词模板只读；**密钥脱敏且脱敏串不回写** |
| `s-agenttask` 自动化 | `lc_agent_task`（定义行 SCHEDULED/PAUSED + 执行行 [立即执行] COMPLETED/FAILED） | 调度状态条（今日 X/10 手动+定时合计、补跑窗口 120 分钟、失败也回写完成时间防死循环）；「立即执行」只跑 STEP_REVIEW 第 1 步选题，1 次调用、不出视频不发布，**产出实时落进流水线 s-pipe**；日限 10 兜底拦截 |
| `s-monitor` 监测 | 聚合发布台账 `PUBS` 同源 | 只报能证伪的事：按平台成功/失败/待 + 按 tid 平台矩阵；**曝光/互动回流明示未接**，不画假曲线 |
| `s-aimember` 成员 | `lc_store_staff`（真实角色枚举）+ `lc_staff_wx_binding`（0 条） | 双 Tab：成员（软停用可恢复，新增默认密码 123456 强制改密）/ 员工微信绑定（公众号配置卡 + 5 步教程 + **真实空态**「暂无绑定记录」）；解绑=软解绑留历史 |
| `s-wxagent` 营销 | 微信营销岗「真发送只登记不自动执行」 | 发送单（对象+内容+时段）点确认才进队列；生成话术 ~430~480 token（WECHAT_MARKETING 已实测计费）明示 |

GEO 两按钮接通：「看报告」→ `GEO:report` 场景（提及率 41%/推荐率 23% 均标 API 口径采样值、竞品依赖 lc_geo_competitor 名单）、「立即巡检」→ GEO 会话（单线程串行、成功才扣费）。矩阵 42~50 号、s-all、s-biz hub、侧栏面板全部同步；屏幕 17→23。验证 `_tools/_shot_ai_center.py` 全绿（九组断言含日限兜底走真实 UI 顶满、零 JS 错误）。

#### 4.3.12 AI 营销六步流程 + 经营页 AI 常驻带（2026-11-06 用户给样稿定调：需要这样）

用户两次给样稿（ybg-master 样稿确认）：① `merchant-ai-marketing.html` 六屏全流程；② `merchant-app.html` 经营页顶部 AI 常驻带四格（截图圈红）——「你看看人家设计的，需要这样」。骨架移植、口径全部换成本店真支持的能力：

**s-mktflow 六步屏**（样稿的「一屏只问一件事、底部只有一个主按钮」）：
- ① 选目标：四个目标用店里的话写（透灰 30 天 0 单 / 工作日下午人少 / 加购 11% / 86 位超期——后两个数来自会员屏真数），不是让商家填表；选完带动方案标题。
- ② 看方案：深色结论头（多卖 8 副 / 花费 ¥0 / 毛利 ¥1,900）+ 四行人话（发在哪 / 长什么样 / 客人怎么来 4 步 flow / 价格）+「先做这个」框 + **诚实折叠**：小红书能发（台账有成功记录）、抖音团购要本地生活服务商授权**没接不假装能上**。
- ③ 点确认：todo 两件（授权已好 ✓ / 价格口径确认）+ 发送时段 chips + **价格是硬闸门：没确认「¥399 与店内一致」点发布会被拦**。
- ④ 看结果：进度条（已提交/已发布/到店开单/看数）+「明天你能看到的 3 个数」用能证伪的口径（台账发布行 / 报暗号开单数 / 让利上限），**明示播放量看不到——回流没接，谁显示谁是编的**。
- ⑤ 第 2 天：真数 vs 预估 cmp（到店 2 副 / ¥798 / 让利 ¥600 全在安全线）+ diag 判断（「卖得慢不是价格问题，别降价，钩子和来的人对不上」）+ 3 个做法单选。
- ⑥ 第 7 天：结算逐笔账（9 副 ×¥399 / 加购 / 进货 / 赠品 → 毛利 ¥2,754）+ 账外两样（新客建档 / 少占库存）+ 一句记住（专属价 ≠ 全场打折）+ 固定动作落 `s-agenttask` + 下一个建议链到会员关怀 + 收尾「这 7 天你只做了 3 件事」do3。

**经营页 AI 常驻带**（样稿 .aibar 四格，注释原话「不是点了没反应的装饰」）：
| 格 | 数 | 口径 | 跳转 |
|---|---|---|---|
| AI 今日待办（深色主格） | 7 件 | **从数据算**：PIPE 待审步骤 + 放行台条数 + 发布失败行 | 流水线 |
| AI 营销清货 | 9 副 | 六步流程第 7 天结算口径 | s-mktflow |
| 本周执行 | 6/14 | AHIST + 今日计数 / 2 启用任务 × 7 天 | s-agenttask |
| AI 搜索提及 | 41% | GEO 屏同一口径 | s-ai GEO |

入口三处：s-wxagent 顶部、MARKETING 会话卡（「按六步流程发起」）、经营页常驻带格 2；步进器可任意跳步。验证 `_tools/_shot_mktflow.py` 全绿（价格闸门拦截 / 单选切换 / 步进器跳步 / 三入口 / 常驻带四格真跳）+ `_shot_ai_center.py` 回归全绿。

#### 4.3.13 开盲盒：线上 + 到店开单抽奖（2026-11-06 用户给样稿 index.html#sec-owner 定调）

样稿顾客主链路：扫码 → 登录 → 参与与方式 → 抽盲盒（扭蛋序列）→ 开盒瞬间（真实链路样板）→ 收银台（券 + 余额）→ 投影大屏。移植成 B 端两屏 + 收款链路打通，**真源口径照宜必购实装版**（先调 `/api/customer/draw/normal` 拿真实结果 `prizeType/prizeValue/drawBatchNo` 再播开盒动画；1=折扣券 2=立减券 3=余额 4=实物）：

**s-box 商家端活动管理**：
- 深色奖池卡：「配镜幸运盒」· 今日已抽 37 / 本期剩余 12 天 / 本期已让利 ¥1,170（让利摆在明面上）；chips：免单不存在·头奖是护理套装 / 概率公开 / 每单限 1 次。
- 实时开奖滚动条（bx-live，CSS 无缝循环两份内容）。
- **参与方式两条真链路**：到店开单=收款成功页出码让顾客扫码抽、当场抽当场抵（→ s-boxdraw）；线上开单=小程序支付成功自动送 1 次抽奖、券进会员卡包（**回调未挂，明示未接**）。
- 奖品与概率公开透明四档（与抽取权重同源）：9 折券 40% / 立减券 ¥50（满 ¥300）30% / 余额 ¥20 20% / 护理液实物 10%。
- 核销台账：BX-xxxx 券码 · 待使用/已抵扣/已核销/已过期；收款核销实时落账。
- 诚实边界明示：**开奖接口本店未实装**，屏上数全是演示口径。

**s-boxdraw 开盒瞬间（顾客视角演示）**：深色舞台 + BLIND BOX 徽 + 扭蛋 SVG；「打开盲盒」→ 先 bxRoll() 拿结果（真链路=先调接口）→ 扭蛋 shake 动画 1.1s → 🎉 补位舞台 + 结果区（cup / 奖名 / 本店第 N 位 / 虚线框券码）→「去收款 · 当场抵扣」；重播复位（舞台/结果/按钮全还原）。**明示演示不写真实中奖记录、不发真券**。

**收款屏券抵扣链路**（CH.boxOff/boxLabel/boxCode）：
- s-boxdraw 抽中 →「去收款」带券跳 s-charge，券提示行（seal-soft 虚线框，可「不用了」退回）；
- 应收 = 原额 − 券额（chAmt/现金找零/POS 刷卡文案/paid 校验四处同用 pay）；**现金输入实时找零 handler 也按抵扣后实收算**（首版漏了这处，测试抓出）；
- 确认到账 → 券落台账「已抵扣」+ 成功页「盲盒券 −¥50 · 实收」两行 + **「给顾客抽一发盲盒」CTA 回 s-boxdraw**（到店闭环收口）；继续收款时券字段清空（cancel 退回 bxWin 可重新带出）。

入口：s-mkt 营销工具 + s-all 营销组 + 侧栏面板；屏幕 23→25。投影大屏样稿有、本店无对应硬件场景，未移植。验证 `_tools/_shot_box.py` 六组全绿（奖池/概率/台账、开盒动画与券码、带券收款应收 1230 找零 70、到账核销台账 5→6、重播/暂停/线上未接口径、零 JS 错误）+ mktflow/ai_center/scan_charge 三套回归全绿。

#### 4.3.14 收款改名「知遇会员」+ 营收明细可退费（2026-11-06 用户指令）

**① 改名（只改显示名，键/接口全不动）**：
- App（预览）：首页常用四格「收款」→「知遇会员」；原收款屏顶栏 →「知遇会员」；财务工具/s-all 两处「收费管理」入口 →「知遇会员」。内部动作词（收款成功/确认收款/收款记录）保留——付钱动作本身还叫收款，改的是功能名。
- 后台源码（**未编译未部署**，上线等用户正式通知）：mod-merchant `layout.html` 左侧菜单「会员管理」→「知遇会员」、「会员数据」→「知遇会员数据」、「收费管理」→「知遇会员收款」；`payments.html`/`charges.html` 页面标题同步；mod-admin `AdminBillingController` pageTitle「收费管理」→「知遇会员收款」、`StoreMemberController` pageTitle「会员管理」→「知遇会员」+ `store/members/list.html` 标题。admin 侧栏无这两词，permissions.html 角色默认权限描述里的「会员管理」是功能语义不动。

> **⚠ 2026-11-09 22:40 用户纠正 —— 本节「会员域」部分作废（规矩 325 / 坑 #263）**：用户明确指出
> 「原来的会员数据不能删除，会员数据是所有会员，知遇会员只是会员数据里面个别客人参加的知遇会员，或者其他会员」。
> 因此后台**会员管理组名与「会员数据」子项名一律恢复**，子集页「入会会员」保留为独立入口，
> 两页各加口径说明与互链；mod-admin 会员管理页的未上线改名撤销回 HEAD。
> 本节里「收费管理 → 知遇会员收款」属 11-06 收款改名指令，**不受本次纠正影响，保持不动**。
> 生产实测：`lc_store_member` 21（全量）/ `lc_fission_member` 5（子集）/ `user_id` 可关联 1。

**② 营收明细（新屏 s-revdetail）**：入口=首页经营雷达「营收」格 + 财务工具；今日实收 ¥8,420 **与财务屏同源同数**、随筛选联动；来源 segbar 默认「所有」（开单收款/会员储值/商品零售/退款，退款为负数行）；点任意一笔展开：会员是谁 + 消费内容 + 单号；「这笔退费」= 生成退款申请 → 状态「退款申请 · 待后台复核」，**退款中金额不计入实收**（8,420→7,140 实测联动）。真实口径：App 只发起，钱不会当场退——后台「交易管理 → 退款管理」（/merchant/refunds，ONLY_REFUND/RETURN_REFUND + audit 审核）通过才退，屏上明示。储值入账不支持从这里退（走财务对账/提现链路），待退款行只读。明细 12 笔可对账到总额（四方对齐习惯同样适用于演示数据）。验证 `_tools/_shot_revdetail.py` 七组全绿 + box/mktflow/ai_center 三套回归全绿。

#### 4.3.15 开单付款码带盲盒码双码并出（2026-11-06 用户指令）

开单屏「收款开单」接上真实行为：点下就地展开双码区（不再是无响应死按钮，坑 #221 同类）。
- **双码并出**：左卡=微信 native 付款码（应收 ¥1,280 + 单号 LC20261106016 + weixin:// 链接示意）；右卡=盲盒码（印红码 + `DRAW?order=单号`），**只在这单参加盲盒活动且活动进行中才出**——盲盒活动暂停时右卡切关闭态（斜杠图 + 「活动恢复后付款码会重新带出盲盒码」），付款码照常。
- **扫码自动参与**：盲盒码即参与资格，顾客扫码免登录免选参与方式，直接进开盒瞬间屏；顶部来源条显示「已自动参与 · 开单付款码 LCxxx」，未支付时 amber「这单还没付款 · 支付成功后才能开」、到账后 jade「支付已核验 · 资格生效」。
- **防白嫖闸门**：未付款先扫盲盒码能进但「打开盲盒」被拦（toast「这单还没付款 · 支付成功后才能开」）。真实链路 = `/pay/status` 轮询到 PAID 后由服务端发参与资格（屏上明示）。
- 状态机 ORDQ{on/paid/no/seed}，与 bxPaused（活动暂停真状态，替代原文字切换）、bxAutoOrder（参与来源单号）联动；「顾客扫盲盒码（演示）」按钮未支付/已支付两态都在。
- s-box 参与方式第一条口径同步：「到店开单 · 付款码带盲盒码双码并出 · 顾客扫码自动参与 · 付款后资格生效」。
- 验证 `_tools/_shot_ordq.py` 六组全绿（双码并出/未付款拦截/到账后开奖/立减券抵扣 1280→1230/暂停关闭态/收起复归）+ box/mktflow/ai_center/revdetail 四套回归全绿；box 旧测试按新口径补「先标记到账再扫盲盒码」步骤。

#### 4.3.16 开盒瞬间照样稿 unbox-live 重做（2026-11-06 用户指令「按我给你设计的来」）

原版（暗舞台+扭蛋+🎉）推翻，照样稿 `unbox-live.html` 结构 1:1 重做，配色换本店纸墨/印红/金 token：
- **舞台**：浅底卡 + 辉光 glow + 胶囊（盖=金 #e8b45a、身=印红 #a63a2e/浅金 #f1d9a6）；**时序照抄样稿**：0.12s 开盖（盖子弹飞 lidPop + 胶囊震动）→ 0.42s 碎纸迸发（10 颗，本店五色）→ 0.52s 母题弹出 → 0.68s 胶囊退场（快退防重叠空窗）→ 0.78s 奖品卡浮现。重播全复位（ubTimers 清理防串场）。
- **四套母题**（造型与样稿 win-shared 逐字对齐，配色各档区分）：9 折券=**价签吊牌**（印红+惠印章）／立减券=**票券票根**（金票+虚线裁切+两侧半圆缺口+门店副券）／余额=**钱包卡片**（钢蓝+金芯片+到账进度条）／护理液实物=**好礼印章**（青瓷绿圆章+12 道光芒+冲击环，样稿第四母题「全免印章」同款换字）。余额场景额外掉 4 枚金币。
- **奖品卡**：「恭喜你 · 本店第 N 位顾客」+「开出 XX」+ chip「已存入卡包/已存入余额账户」（余额场景切钢蓝）+ meta 三列（使用限制/有效期 30 天/适用商户=镜之眼·3 号店）——照样稿 prize-card 三段。
- **信息卡三行**：开奖播报（真实文案「恭喜！您抽中了XX，请到店出示领取」+ 状态 tag）/ 中奖音效（`{scene}_t1.wav` + 状态 tag）/ 券码 BX-XXXX + 重播按钮。**音效与语音本店未接真实资源，tag 诚实标「未接」**（样稿走 ybgtc.com 真实 /h5/fx + tts，实装时接同一套）；等待→未接的 tag 变化也是演出节奏的一部分。
- 测试锚点（#bxOpen/#bxReveal.show/#bxPrize/#bxCode/#bxRankN/#bxActs）全保留，box/ordq 两套原测试零改动通过；验证四母题截图各一张（mf_discount/coupon/balance/gift）+ box/mktflow/ai_center/revdetail 五套回归全绿。

#### 4.3.17 AI 全链路端到端跑通（2026-11-06 用户指令「把 AI 相关的流程跑通」）

新写 `_tools/_shot_ai_e2e.py`：一个会话把 AI 链路从头串到尾，11 组断言全绿、零 JS 错误——
① 基线：经营页常驻带 4 格、AI 今日待办从数据现算（初始 7 件 = PIPE WAIT 步 + 放行台 3 + 发布失败 1）；
② 数字员工六入口真跳转（airoster/agenttask/monitor/aimember/wxagent/aiconf）；
③ 名册 11 卡点卡进对应岗位会话（会话头带出岗位名）；
④ GEO 看报告场景（API 口径采样值明示）；
⑤ 自动化任务「立即执行」：执行历史 3→4、今日计数 3→4、选题产出实时落流水线（待审 +1）；
⑥ 流水线五步逐步审核：5 次独立判定通过、每步过完 AI 接着跑下一步（1.4s 生成等待）；
⑦ 最终审核独立闸：五步全过只显示「可发布 · 待最终审核」，点「最终审核并发布」才 DISPATCHED（两道闸口径）；
⑧ 放行台：内容条直接放行摘除、发货条未勾满按钮 disabled（服务端校验前置）、四项勾满放行、剩余条驳回落库，队列清空；
⑨ 经营页常驻带联动：审完 + 放行完 AI 今日待办 7 件→5 件实时变化；
⑩ 发布台账 10 行 + 内联视频可播 + 内容监测与台账同源（回流未接明示）；
⑪ AI 营销六步：价格未确认发布被拦 → 确认 → 发布 → 复盘 → 结算 ¥2,754。

**修掉的两个真问题**：
1. 联动缺口：`renderAibar` 原来只在 `renderAtask` 里被调——流水线审核、放行台放行后经营页「AI 今日待办」不更新。现 `renderPipe/renderGate` 末尾都同步调用。
2. 由 1 引出的初始化顺序崩溃：init 时 `renderPipe()`（L4603）先于 `var GATE/AHIST` 赋值执行，`renderAibar` 读 `GATE.length` 抛 TypeError，**把 IIFE 后半段初始化全部截断**（常驻带空、roster/atask/monitor/agents 都没渲染）。修法：`renderAibar` 内全部改防御式取值（`typeof X==='undefined'||!X ? [] : X`），调用顺序无关化；不把 `renderPipe()` 挪位置（改动最小）。

**导航补记**：侧栏面板没有 pipe/gate/publish 三个屏的按钮（设计如此，入口在数字员工屏内），E2E 走 `s-ai → data-go` 真实路径。`_shot_pipeline.py` 有一处旧导航（首页 `data-go="ai"`，该入口早改成了 pipe）同步修正为侧栏路径。

**回归**：ai_center/pipeline/publish/pub_video/mem_ai/mktflow/revdetail/scan_charge/bills/box/ordq **11 套全绿**。

#### 4.3.18 流水线补起点：发起一条内容 + 全程总览条（2026-11-06 用户指令「开始整个过程没有」）

用户指出流水线只有「看已有任务」，没有从头发起一条的入口。补齐三样：
- **s-pipe 顶部「＋ 发起一条内容 · 从选题开始」主按钮**（原「重跑失败」保留在 topbar）；
- **全程总览条 `#pipeFlow`**：选题/标题/正文/脚本/建议五节点，每节点实时显示「X 待审 / Y 生成中 / —」（按 pipeBlocker 落点统计），卡在哪一眼看到；renderPipe 每次刷新重算；
- **新屏 s-pipenew（屏幕 26→27）**：定方向不做表单——4 张目标卡（每张带真实依据：库存 18 副/90 天 0 单等）→ 3 个 AI 推荐选题（口径标明：近 30 天到店+库存）→ 自定义选题输入框（回车即成）→ 平台多选（6 平台只列已绑定 3 个，未绑 3 个灰显划线，点了提示先去绑定）。
- **发起行为**：只跑第 1 步选题（1 次调用 ≈1.5s），产出后停下等人审，直接进 pipeone 展示五步竖轨；屏上写明「不生成视频、不发布，通过一步才跑下一步，五步全过≠派发」。新任务 PL-114x 带 src:'发起'，列表/待审计数/全程条/aibar 全联动。拦截：没选题拦、零平台拦、未绑平台拦。
- **顺手修的真冲突**：营销六步的通用点选处理原来用 `.mf-goal/.mf-chip/.mf-opt` 全局选择器，会把发起屏的选中态清掉（toast 出现「已选：undefined」实锤）——三处选择器全部加 `#s-mktflow` 作用域。
- 验证 `_tools/_shot_pipe_new.py` 六组全绿（起点齐/拦截/自定义选题发起只跑第 1 步/列表与全程条联动/五步→最终审核→已派发全程接通/零 JS 错误）+ 全部 12 套回归全绿。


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
