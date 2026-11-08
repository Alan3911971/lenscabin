# LensCabin 店员端 App 开发交接文档 v1

> **文档性质**：交接手册。给接手的开发团队照着做，不是汇报材料。
> **建立时间**：2026-11-08 ｜ **事实基线**：2026-11-08 生产实测 + git 工作区 + `_app_full_preview.html`（64 屏设计稿）
> **配套文件**：`LensCabin全端设计文档.md`（设计真源 §4.3 店员端 App）/ `docs/公众号验证码登录_交接文档_v1.md`（登录模块，本文 §10 只做引用）/ `规矩文档.txt`（行为铁律）/ `踩坑日志.md`（教训）
> **冲突裁决**：本文档与生产实况冲突时以生产为准，并回填本文档；与 `LensCabin全端设计文档.md` 冲突时以设计文档为准（本文只做工程落地口径）。

---

## 0. 这份文档怎么用

1. **先读 §1 和 §3**：搞清楚「现在线上跑的是什么」和「要做的 64 屏是什么」——这两件事差得很远，混起来会做出第三样东西。
2. **§6 是逐屏施工单**：64 屏每一屏的归属、形态、后端有没有接口，都在那一张表里。开工前按屏认领。
3. **§8 是接口缺口清单**：46 屏没有 App 接口。先做接口再做页面，否则页面只能拿假数据糊上去，验收时全部返工。
4. **§16 是上线前必修项**：6 个已知缺陷里有 2 个 P0（令牌可伪造、写接口无角色校验），不修不许放量。
5. 本文不重复讲业务规则（去设计文档）、不重复讲登录方案（去公众号交接文档）、不重复讲服务器接入（去 `运维接入与发版规范.md`）。

---

## 1. 一句话结论

**线上 App 是一个能用的「开单工具」（12 页），设计稿是一个完整的「门店经营系统」（64 屏）。两者之间差 46 屏的后端接口和约 52 屏页面。**

具体：

| 维度 | 线上现状 | 设计稿目标 | 差距 |
|---|---|---|---|
| 页面 | 12 个独立 HTML | 64 屏（57 屏可达） | 约 50 屏要新做 |
| 后端接口 | 34 个 `/merchant/api/app/*` | 需要覆盖 64 屏 | 46 屏无接口（约 55 个端点） |
| 功能目录 | 无（靠记忆力找入口） | 9 组 64 项带搜索 + 形态徽标 | 全新 |
| 经营分析 | 工作台 6 个数字 | 10 页 80 KPI 60 面板（对齐 PC 大屏） | 全新 |
| 营销 | 无 | 14 项，含建单→审核→发布→结算闭环 | 全新 |
| 数字员工 | 只有 AI 开单会话 | 10 项，覆盖流水线/放行台/发布/监测/GEO | 全新 |

**这不是「把设计稿切图」的活，是「补后端 + 重写前端」的活。** 谁按纯前端项目报价，一定做不完。

---

## 2. 交付范围（三层，别混）

App 由三层组成，改动代价完全不同。交接时必须分清你在改哪一层。

| 层 | 位置 | 改动代价 | 谁维护 |
|---|---|---|---|
| **页面层** | 生产 `/www/wwwroot/lenscabin.com/storeapp/*.html`（nginx 直出静态，**不在 jar 里**） | 传静态文件即可，**不用重编 APK** | 前端 |
| **接口层** | `mod-merchant` 的 `/merchant/api/app/**`（反代 8090） | 要 `mvn -Pprod -pl mod-merchant -am package` + 换 jar + 重启 | 后端 |
| **壳层** | `_app_v2/android/`（MainActivity，约 14.6KB，**壳内无任何 assets**） | 只有改壳才重编 APK 发版 | Android |

**这张表决定了迭代节奏**：改页面当天可上线；改接口要走发版流程；改壳要店员重装 APK。所以**能放页面层的绝不放壳层**。

---

## 3. 现状盘点（2026-11-08 实测，不是回忆）

### 3.1 生产在跑的 App

**页面**（`/www/wwwroot/lenscabin.com/storeapp/`，共 12 个 HTML + 3 个静态资源）：

| 文件 | 大小 | 职责 |
|---|---|---|
| `login.html` | 3,246 B | 员工账号密码登录，token 存 localStorage |
| `todo.html` | 27,652 B | 工作台：四组待办计数 + 卡片流 |
| `orders.html` | 8,612 B | 订单列表（多段过滤） |
| `order.html` | 74,463 B | 开单（会员带入 / 商品 / 验光处置单 / 收款） |
| `processing.html` | 37,081 B | 加工台（分配加工人 / 推进工序） |
| `ship.html` | 45,756 B | 发货（快递公司 + 单号） |
| `records.html` | 30,688 B | 记录（试戴记录 / 现场建档） |
| `refunds.html` | 36,363 B | 售后审核（通过 / 驳回 / 收货退款） |
| `fission.html` | 16,822 B | 知遇会员提现审核（列表 / 打款 / 驳回） |
| `me.html` | 21,827 B | 我的（身份 / 权限 / 业绩 / 改密码入口） |
| `change-password.html` | 5,764 B | 改密码 |
| `chat.html` | 78,188 B | AI 开单助手（拍照 / 视频 / 语音 / 文字 → 草稿 → 确认成单） |
| `app.css` | 18,753 B | 公共样式（移动端基础组件） |
| `native.css` | 43,531 B | 原生风格骨架（sticky 顶栏 / 整页滚动 / fixed 底栏 + 安全区） |
| `app.js` | 43,497 B | 公共 JS（Token / 请求封装 / AppApi 接口表 / AppGo 跳转） |

**壳**（`_app_v2/android/`）：

| 项 | 值 |
|---|---|
| 包名 | `com.lenscabin.storeapp`（与试镜舱 `com.lenscabin.tryonkiosk` 独立，可并存） |
| 版本 | versionCode **8** / versionName **1.0.7** |
| minSdk / targetSdk | 24 / 34 |
| 入口 | `https://lenscabin.com/storeapp/login.html` |
| 权限 | INTERNET + ACCESS_NETWORK_STATE + CAMERA（**不申请存储权限**） |
| 缓存策略 | `LOAD_NO_CACHE` + 按 `VERSION_CODE` 记档的 `clearLegacyCacheOnce()` |
| 语音桥 | `AndroidVoice.start()` → 系统 `RecognizerIntent`（WebView 本身不带 SpeechRecognition） |
| 站外链接 | 交系统浏览器打开，不在壳里跳（否则回不来） |
| SSL | 出错只提示，**绝不** `proceed()` |

**接口**：34 个，清单见 §7。

### 3.2 设计稿是什么

`_app_full_preview.html`（仓库根，1,041,608 B / 13,729 行，单文件）：

- **64 个屏**，用 `show(id)` 显隐切换 + `stack` 栈式返回，`TABOWN` 决定底栏归属
- **542 个可点元素**全部跑过点击闭环审计（BFS 爬行），57 屏可达，**0 个 console 报错**，全稿自指 0 条
- **9 组 64 项功能目录**（`s-all`），每项带形态徽标 N/L/R/S
- **每屏带「口径注释」**（`NOTED` 对象，38 屏有），写明这屏的数据真源、哪段是演示、哪段有接口
- 设计 token 收敛在一处 `:root`（纸墨配色 + 4 档圆角 + 44px 触控高度），见 §11

设计稿的三个价值，交接时别丢：

1. **它不是一个 UI 稿，是可点通的交互原型**——每屏的数据、状态机、拦截条件都写死在 JS 里，可以直接作为验收基准。
2. **`NOTED` 里那 38 段注释是「后端口径说明书」**——它明确写了「这一屏哪部分是演示数据、哪部分有真接口」。落地时按它取数，不要自己猜。
3. **`s-all` 的 64 项目录是覆盖承诺的兜底入口**——后台新增任何功能不同步这个目录，视为交付不完整。

### 3.3 两者差多少

**12 个页面在 64 屏里的对应关系**：

| 现有页面 | 设计稿屏 | 覆盖度 |
|---|---|---|
| `todo.html` | `s-home` 工作台 | 部分（缺经营雷达、缺 AI 常驻带、缺内容发布卡） |
| `orders.html` | `s-orders` 单据 | 部分（缺评论段、缺卡点筛选） |
| `processing.html` | `s-orders` 加工段 + `s-detail` | 部分（缺工序时间线） |
| `ship.html` | `s-orders` 发货段 | 部分 |
| `refunds.html` | `s-orders` 退款段 | 部分（缺「同意退 ¥620」这类金额上按钮） |
| `order.html` | `s-order` 开单 | 大体一致（缺双码并出、缺盲盒码） |
| `records.html` | `s-tryon` 试戴顾客 | 部分（缺「试了没买」判据与排序） |
| `chat.html` | `s-chat` AI 会话 | 部分（缺 Agent 选择器、缺各岗位差异化产出） |
| `fission.html` | `s-charge` 子页 / `s-cash` 提现审核 | 部分 |
| `me.html` | `s-me` 我的 | 部分 |
| `change-password.html` | `s-me` 子页 | 一致 |
| `login.html` | 设计稿没画（登录在改造中，见 §10） | — |

⇒ **约 12 屏等价已实装，约 52 屏是新的。**

### 3.4 基线声明：git 里的 App 曾落后生产 2 个文件（**已于 2026-11-09 回捞对齐**）

**当前状态：已对齐，可以直接拿工作区当基线。** 保留本节是为了说明「为什么会有这次回捞」，以及防止有人从老 commit 里 checkout 出一个落后的版本。

2026-11-08 实测时，本地 `_app_v2/` 与生产 `storeapp/` 的 md5 对比（历史记录）：

| 文件 | 回捞前本地 md5 | 生产 md5 | 结论 |
|---|---|---|---|
| `chat.html` | `34f2912f…`（71,507 B） | `8c13596e…`（78,188 B） | ❌ 生产更新 |
| `app.js` | `21537fca…`（41,728 B） | `9adfbd6f…`（43,497 B） | ❌ 生产更新 |
| 其余 10 个 HTML + `app.css` + `native.css` | 与生产一致 | — | ✅ |

2026-11-09 00:20 已回捞，回捞后本地 md5 与生产**逐字节一致**：`chat.html = 8c13596e…`、`app.js = 9adfbd6f…`。diff 为 +179/−3，全部是视频/语音开单，没有混入其他改动：

- `app.js` +29 行：`AppApi.aiRecognizeVideo(file)`（上传视频，服务端 cv2 均匀抽帧）、`AppApi.aiAudio(file)`（录音 → 服务端 ASR → 回填 `transcript`）。
- `chat.html` +153 行：加号面板新增「🎬 视频」入口、`pickVideo()`、底部提示文案改为「打字 / 拍照 / 视频 / 语音开单」、`app.js` 版本号 `v=20261022b` → `v=20261103a`，以及尾部的「语音 / 视频输入补丁」脚本块。该补丁块只重挂 `window.voiceSupported / startRec / stopRec`，**不改设计稿定稿的交互层**（手势、语音态、动画全部复用原实现）——所以新增页面时若也做语音，照这个「补丁挂全局名」的模式来，不要复制粘贴整段手势逻辑。

复现命令（只读，任何时候可以再跑一遍对账）：

```bash
ssh lenscabin "cat /www/wwwroot/lenscabin.com/storeapp/chat.html" > /tmp/p_chat.html
ssh lenscabin "cat /www/wwwroot/lenscabin.com/storeapp/app.js"   > /tmp/p_app.js
md5sum _app_v2/chat.html _app_v2/app.js /tmp/p_chat.html /tmp/p_app.js
# 期望：_app_v2 与 /tmp 两组 md5 两两相同（8c13596e… / 9adfbd6f…）
```

工单里记的是「App 拍照识别已修好」——修的是**后端 jar**（`normalizeImageUrls()` 相对路径补全，坑 #197），前端这两个文件是另一条线，同样不能让它们丢。

---

## 4. 技术路线（已定：继续 WebView 混合，按 Tab 拆多页）

### 4.1 结论（决议，不再讨论）

**继续用 WebView 混合壳，不转原生。** 但要把「单文件 SPA」改成「按 Tab 分页的多页应用」。

这一条**已经拍板**，不用再开会论证。理由在 4.2~4.3，落地拆法在 4.4。若后续有人提「转原生」，请先逐条回答 4.2 表里那五个理由是否仍成立——任一不成立再议。

### 4.2 为什么保留 WebView

| 理由 | 具体 |
|---|---|
| 迭代速度 | 改页面传静态文件即生效，不用发 APK、不用店员重装、不用应用商店审核 |
| 现状资产 | 12 页 + `app.js` 的接口封装 + 壳的语音桥/缓存策略，全部可复用，没有沉没成本问题 |
| 设备环境 | 门店设备是安卓平板/手机，机型杂、系统旧（minSdk 24），原生适配成本高、收益低 |
| 已踩过的坑都有结论 | 缓存、返回键、SSL、站外链接、emoji 豆腐块、语音识别——六个坑的解法都写在壳里了 |
| 团队门槛 | 前端会写 HTML/CSS/JS 就能上手，不需要 Android 经验 |

**什么情况下才该转原生**：需要蓝牙称重/打印、需要后台常驻推送、需要离线大表格。当前三项都不需要（打印走网络、推送走公众号、离线不做）。

### 4.3 为什么不能继续用单文件

设计稿是 1 个文件 13,729 行、64 屏。直接上线有三个硬问题：

1. **首屏体积**：1MB HTML 在门店弱网下拉一次 8~15 秒，店员会以为 App 坏了。
2. **协作冲突**：64 屏在一个文件里，两个人同时改必冲突，且冲突在 13,000 行里几乎无法人工解。
3. **缓存失效粒度**：改一个屏要重下整包，与「改页面立刻生效」的初衷相反。

### 4.4 组织方式（定稿）

**按底栏 5 槽拆物理页面，页内多屏用 `show()` 显隐。**

| 物理页面 | 承载的屏 | 说明 |
|---|---|---|
| `login.html` | 登录 + 公众号验证码浮层 | 已有，改造 |
| `home.html` | `home` / `tryon` / `members` / `member` / `order` / `me` / `staff` / `sys` / `publish` / `scanx` | 工作台为根，其余为二级 |
| `goods.html` | `goods` / `scan` / `erp` / `aierp` / `erpnew` | 商品与进销存 |
| `ai.html` | `aipick` / `chat` / `airoster` / `aiconf` / `agenttask` / `monitor` / `aimember` / `wxagent` / `wxwork` / `ai`(GEO) / `techop` | AI 入口 + 数字员工管理 |
| `orders.html` | `orders` / `detail` / `pipe` / `pipenew` / `pipeone` / `gate` | 单据 + 内容流水线 |
| `biz.html` | `biz` / `bizana` / `mkt` / `mktflow` / `coupon` / `seckill` / `groupbuy` / `discount` / `pricezone` / `mktc` / `mktnew` / `mktaudit` / `mktpub` / `mktbuy` / `mktgap` / `box` / `boxdraw` / `fin` / `rec` / `paylist` / `bills` / `cash` / `revdetail` / `revcust` / `recdetail` / `deco` / `all` / `charge` | 经营，最大的一页（28 屏），可再拆 `biz-mkt.html` / `biz-fin.html` |
| `c-*.html` | `cact` / `cgroup` / `corder` / `cpaid` | C 端承接页，是「另一套产品」，独立目录，不走 App 鉴权 |

**共享资源**：`app.css`（组件）+ `native.css`（骨架）+ `app.js`（Token/请求/接口表）+ 新增 `screens.js`（屏切换与路由）。**每页只引自己需要的渲染函数**，不要把所有渲染逻辑塞进一个大 js。

**路由**：URL 加 `#s-xxx` 支持页内深链与刷新还原；跨页跳转用 `AppGo('goods.html#s-scan')`。

**屏归属的唯一真源**：`_app_v2/_nav_map.json`（由 `_tools/gen_nav_map.py` 生成）。
该脚本会读 `_app_full_preview.html` 里全部 `id="s-*"` 与映射的 64 条逐一对账，输出
「重复归属 / 原型有但未归属 / 映射有但原型没有 / 覆盖率」，有差异直接退出码 1。
**改归属只改脚本里的 `TABS` 再重跑，不要手改 JSON。**
（对账首跑就抓到一个真漏项：`s-mktflow` 原先没被归入任何一页，64 屏只覆盖了 63 屏，上表已补。）

---

## 5. 信息架构与导航

### 5.1 底栏 5 槽（设计稿已定稿，不要改）

1. **工作台** — 待办条（4 格）+ 经营雷达（6 指标）+ 常用 4 格 + 营销卡 + 待办流
2. **商品** — 商品 / 套餐 / 品牌 / 分类 + 进销存（入库 / 出库 / 盘点 / 库存总览 / 待确认）
3. **AI（正中凸起红钮）** — 唯一 AI 入口，先进 Agent 选择器
4. **单据** — 订单 / 加工 / 发货 / 退款 / 评论 五段过滤（同一列表骨架，不复制页面）
5. **经营** — 会员 / 导购 / 试戴 / 营销 / 财务 / 数字员工 / 装修 / 设置，二级分组宫格

**「我的」不在底栏**：走工作台右上角头像进入。理由是 390px 宽度下 6 个槽每格 65px，图标 + 中文标签会挤到不可读。

### 5.2 三条入口铁律（来自设计稿，落地必须遵守）

1. **AI（使用）与数字员工（管理）是两件事，不许合并成一个菜单。** AI = 会话面（选岗位 → 干活 → 出结果）；数字员工 = 管理面（名册 / 上线状态 / 流水线 / 自动化 / 成员 / 额度）。
2. **「AI 试戴」和「会员」是工作台常用格的前两格，「手动开单」不再是独立入口。** 开单只能在会员链路里做——开单必须挂在人身上，否则又出一批无主订单。
3. **切换 Agent = 新建会话**，不在同一上下文续聊。各岗位 system prompt 与工具边界不同，串上下文会出越权建议。

### 5.3 功能目录（`s-all`）是覆盖承诺

9 组 64 项，带搜索与形态徽标。**后台新增任何入口，不同步这张目录视为交付不完整**（对应 `LensCabin全端设计文档.md` §4.3.1）。

形态统计（按设计稿实测）：**N 17 / L 28 / R 14 / S 5**。

- **N 原生**：完整增删改查，移动端一等公民
- **L 列表+轻编辑**：列表与详情完整，编辑用简化表单
- **R 只读看板**：只展示，写操作回 PC，**必须带「去电脑处理」出口**
- **S 扫码/拍照专用**：移动端独有形态

**R 类是唯一允许的功能降级**，且降级必须写在界面上，不能只藏在文档里。

---

## 6. 64 屏逐屏交接表

**读法**：
- **形态**：N / L / R / S（见 §5.3）
- **后端**：
  - ✅ 有真接口，可直接接
  - 🟡 部分有（该屏某些子页有接口，其余缺）
  - ❌ 无接口，必须先建（§8 有对应分组）
  - — 不需要接口（导航页 / 说明页 / C 端承接）
- **优先级**：P0 = 首版必须（不做店员没法干活）；P1 = 第二版；P2 = 可后置

| # | 屏 id | 名称 | 归属 Tab | 形态 | 后端 | 优先级 | 备注 |
|---|---|---|---|---|---|---|---|
| 1 | `home` | 工作台 | 工作台 | N | ✅ `/todo` | P0 | 经营雷达 6 指标中「内容发布」无接口 |
| 2 | `all` | 全部功能 | 经营 | — | — | P0 | 纯前端目录，9 组 64 项 + 搜索（设计稿顶栏印的是 61，属设计稿笔误，以 64 项为准） |
| 3 | `orders` | 单据（五段） | 单据 | N | 🟡 | P0 | 订单/加工/发货/退款有；**评论段无接口** |
| 4 | `detail` | 订单详情 | 单据 | N | ✅ `/orders` 内联 | P0 | 缺「工序时间线」字段，见 §9.3 |
| 5 | `order` | 开单 | 工作台 | N | ✅ `POST /orders` | P0 | 会员带入 + 验光处置单 + 折让 + 券/余额 |
| 6 | `goods` | 商品与库存 | 商品 | N | 🟡 | P0 | 商品列表 ✅；套餐/品牌/分类 ❌ |
| 7 | `scan` | 盘点 | 商品 | S | ❌ | P1 | 后端 `Stocktake` 只有 `notes`，无 reason 列 |
| 8 | `erp` | 进销存 | 商品 | — | ❌ | P1 | 入库/出库/总览，后台接口是 session 鉴权 |
| 9 | `aierp` | AI 录入（进销存） | 商品 | S | ❌ | P2 | 语音/拍照建入库单 |
| 10 | `erpnew` | 新建入库单 | 商品 | L | ❌ | P2 | 三要素：供应商 / 品项数量 / 批次 |
| 11 | `members` | 会员列表 | 工作台 | N | ✅ `/members` | P0 | 四筛选：全部/待跟进/本月生日/高价值 |
| 12 | `member` | 会员详情 | 工作台 | N | ✅ `/customers/{id}` | P0 | 处方历史 + 消费记录 + 两个开单动作 |
| 13 | `tryon` | 试戴顾客 | 工作台 | L | ✅ `/tryon-records` | P0 | 判据 `converted=0` 且近 30 天；**只读** |
| 14 | `chat` | AI 会话 | AI | N | ✅ `/ai/*` | P0 | 拍照/视频/语音/文字 → 草稿 → 确认 |
| 15 | `aipick` | 选 Agent | AI | — | — | P0 | 13 个岗位，`realized=false` 必须置灰 |
| 16 | `me` | 我的 | 工作台 | N | ✅ `/my` | P0 | 身份 / 权限 / 业绩 / 改密码 |
| 17 | `staff` | 门店与员工 | 工作台 | L | 🟡 `/staff` | P1 | 员工与导购有接口；**角色权限只读、设备无接口** |
| 18 | `sys` | 系统设置 | 工作台 | L | ❌ | P2 | 模型充值真口径；字典/参数/日志全缺 |
| 19 | `scanx` | 扫一扫 | 工作台 | S | ❌ | P1 | 顾客码开单 + 礼包核销，两个码都缺端点 |
| 20 | `charge` | 知遇会员 | 工作台 | N | 🟡 | P1 | 提现 ✅；收款/结算/裂变子页缺 |
| 21 | `cash` | 提现审核 | 经营 | L | ✅ `fission/withdraws*` | P1 | 打款真调微信商家转账 |
| 22 | `biz` | 经营（导航） | 经营 | — | — | P0 | 8 宫格 + 「今日需要你决定」 |
| 23 | `bizana` | 经营分析 | 经营 | R | ❌ | P1 | PC 全渠道大屏 1:1，10 页 80 KPI 60 面板 |
| 24 | `mkt` | 营销概览 | 经营 | R | ❌ | P1 | 结果先行（核销率/带动 GMV/成团/拉新） |
| 25 | `coupon` | 优惠券 | 经营 | L | ❌ | P1 | 券列表 + 领取核销台账 |
| 26 | `seckill` | 秒杀 | 经营 | L | ❌ | P1 | 库存三态 + 场次 |
| 27 | `groupbuy` | 拼团 | 经营 | L | ❌ | P1 | 活动 + 进行中的团 |
| 28 | `discount` | 折扣 | 经营 | L | ❌ | P1 | 多副阶梯 + 新客首单 |
| 29 | `pricezone` | 价格专区 | 经营 | L | ❌ | P2 | 只有名字，商品未挂靠 |
| 30 | `mktc` | 活动中心 | 经营 | L | ❌ | P1 | 建单 → 审核 → 发布 → 进行 → 结算 |
| 31 | `mktnew` | 新建活动 | 经营 | N | ❌ | P1 | 五步向导，每步只填一种 |
| 32 | `mktaudit` | 活动审核 | 经营 | L | ❌ | P1 | 风控自检 + 通过/驳回 |
| 33 | `mktpub` | 发布 | 经营 | L | ❌ | P1 | 检查项 + 投放位 + 定时 |
| 34 | `mktbuy` | 顾客怎么买 | 经营 | R | — | P2 | 顾客视角说明页，不取数 |
| 35 | `mktgap` | 还差什么 | 经营 | R | — | P2 | 数据/服务/承接 11 条缺口公示 |
| 36 | `cact` | 秒杀活动页 | C 端 | — | ❌ | P2 | C 端承接，走 site-api 不走 App 鉴权 |
| 37 | `cgroup` | 拼团参团页 | C 端 | — | ❌ | P2 | 同上 |
| 38 | `corder` | 确认订单 | C 端 | — | ❌ | P2 | 同上，锁库存 15 分钟 |
| 39 | `cpaid` | 支付结果 | C 端 | — | ❌ | P2 | 核销码 / 待成团 两态 |
| 40 | `fin` | 财务 | 经营 | R | ❌ | P1 | 今日实收按支付方式拆 |
| 41 | `rec` | 财务对账 | 经营 | R | ❌ | P1 | 系统 vs 平台账单，只核对不改账 |
| 42 | `paylist` | 收款明细 | 经营 | L | ❌ | P1 | 一种收法下谁付的、各付多少 |
| 43 | `bills` | 对账单 | 经营 | L | ❌ | P2 | 平台按月出单，门店只读 |
| 44 | `revdetail` | 营收明细 | 经营 | L | ❌ | P1 | 点一笔看会员，退费只发起 |
| 45 | `revcust` | 顾客消费明细 | 经营 | L | ❌ | P1 | 按人归因，支付方式逐笔 |
| 46 | `recdetail` | 消费凭证 | 经营 | R | ❌ | P2 | 单笔抵扣与支付明细，只读 |
| 47 | `deco` | 店铺装修 | 经营 | L | ❌ | P2 | 模板/页面/图片/配置四子页 |
| 48 | `ai` | 数字员工 | 经营 | N | ❌ | P1 | 待办流 + GEO 入口 |
| 49 | `airoster` | 数字员工名册 | 经营 | L | ❌ | P1 | 状态由「能否查到产出表」判定 |
| 50 | `aiconf` | 数字员工配置 | 经营 | L | ❌ | P2 | 品牌/模型/商品/提示词，密钥脱敏 |
| 51 | `agenttask` | 自动化任务 | 经营 | N | ❌ | P1 | `lc_agent_task`，开关 + 立即执行 |
| 52 | `monitor` | 内容监测 | 经营 | R | ❌ | P1 | 只报能证伪的事，曝光回流未接 |
| 53 | `aimember` | 成员管理 | 经营 | L | ❌ | P1 | 成员 + 员工微信绑定 |
| 54 | `wxagent` | Agent 营销管理 | 经营 | L | ❌ | P2 | 微信个人号群发只登记不自动执行 |
| 55 | `wxwork` | 微信营销工作台 | 经营 | L | ❌ | P2 | 上屏看 Agent 操作，下屏话术审核下发 |
| 56 | `mktflow` | AI 营销六步 | 经营 | L | ❌ | P2 | 一屏只问一件事，价格是硬闸门 |
| 57 | `box` | 开盲盒 | 经营 | L | ❌ | P2 | 奖池/概率/核销台账，开奖接口未实装 |
| 58 | `boxdraw` | 开盒瞬间 | 经营 | — | ❌ | P2 | 顾客视角演示，先拿结果再播动画 |
| 59 | `pipe` | 内容流水线 | 单据 | L | ❌ | P1 | 五步逐步审核，待办流排序 |
| 60 | `pipenew` | 发起内容 | 单据 | N | ❌ | P1 | 只跑第 1 步选题，1 次调用 |
| 61 | `pipeone` | 流水线任务 | 单据 | L | ❌ | P1 | 当前步产出 + 四选一审核 |
| 62 | `gate` | 放行台 | 单据 | R | ❌ | P1 | 评分 + 签字，签字≠发出 |
| 63 | `publish` | 内容发布 | 工作台 | L | ❌ | P1 | 台账 + 视频内联播放 + 到店归因 |
| 64 | `techop` | 技术运维 | AI | L | ❌ | P2 | 运维授权口令进岗，只出稿/补丁/报告 |

**统计**：✅ 9 屏 ／ 🟡 4 屏 ／ ❌ 46 屏 ／ — 5 屏。**P0 共 13 屏，P1 共 31 屏，P2 共 20 屏。**

**P0 13 屏 = 首版可交付的最小闭环**：登录 → 工作台（含经营导航）→ 会员 → 开单 → 单据（订单/加工/发货/退款）→ AI 开单 → 试戴顾客 → 我的。这套跑通，店员就能干活；其余是店长和运营用的。

---

## 7. 后端接口现状（34 个，可直接接）

全部前缀 `/merchant/api/app`，鉴权 `Authorization: Bearer <token>`，除 `login` 外全部要 token。共 34 个端点：Read 类 15 个（下表 13 条 + `products/quick-create`、`tryon/claim` 两个写动作，见 §7.2）、Write 类 9 个、AI 6 个、知遇会员 4 个。

### 7.1 只读（`MerchantAppReadController`）

| 接口 | 说明 | 关键口径 |
|---|---|---|
| `POST /login` | 员工账号密码 → token | 校验与后台登录一致（防刷锁定 / 停用检查 / BCrypt）；成功后不写 session |
| `GET /todo` | 工作台四组聚合 | 计数取实际列表长度，不写死 |
| `GET /orders` | 订单列表 | `status` / `processingStatus` / `keyword` / `page` / `size`；**分页假（全表 subList）** |
| `GET /tryon-records` | 试戴记录 | `unassignedOnly` / `page` / `size` |
| `GET /products` | 商品列表 | `needProcessing` 原样透传：`bit(1)` 三态，**`NULL` ≠ `0`** |
| `GET /products/create-logs` | 现场建档统计 | 记录页「现场建档」tab |
| `GET /customers/{memberId}` | 顾客详情 | 含历史订单与验光处置单 |
| `GET /processing` | 加工台队列 | `processingStatus` |
| `GET /refunds` | 售后列表 | `status` |
| `GET /staff` | 员工 + 导购档案 | 店长分配业绩用 |
| `GET /express-companies` | 快递公司字典 | App 与后台读同一份，**不许各硬编码** |
| `GET /tryon-unassigned-count` | 未归属试戴数 | 记录页角标 |
| `GET /members` | 会员检索 | 姓名 / 手机号 / 微信昵称任一命中；**空 keyword 返最近到店（非空列表）** |

### 7.2 写入（`MerchantAppWriteController`）

| 接口 | 说明 | 红线 |
|---|---|---|
| `POST /orders` | 开单 | 必须带 `customerId`；金额算法唯一源 `GuideOrderPricingService` |
| `POST /orders/{id}/prescription` | 改验光处置单 | 值没变直接报错，**不给假成功** |
| `POST /ship` | 发货 | 触发态是 `status=='PENDING_DELIVERY'`，不是 `delivery_mode` |
| `POST /refund/audit` | 售后审核 | `action` 必须传枚举值，**不许把按钮文案当值提交** |
| `POST /processing/assign` | 分配加工人 / 推进工序 | 已修 P0：`processingStatus` 现在真的写库 |
| `POST /outsource` | 标记/取消外包 | — |
| `POST /processing/params` | 加工参数 | 机号/中心厚度/边缘厚度 |
| `GET /my` | 我的 | 身份 + 权限 + 业绩 |
| `POST /password` | 改密码 | — |
| `POST /products/quick-create` | 现场建档 | **标签照是硬要求**：没照片一律拦住（店长事后审价的唯一依据） |
| `POST /tryon/claim` | 认领试戴记录 | 非店长不能指定别人（那是替别人决定业绩） |

### 7.3 AI（`MerchantAppAiController`）

| 接口 | 说明 |
|---|---|
| `GET /ai/drafts` | 最近草稿 |
| `POST /ai/upload` | 上传图片，返回 `/merchant/ai-files/...` 已放行静态路径 |
| `POST /ai/recognize` | 拍照 / 视频识别（`videoUrl` 走服务端抽帧） |
| `POST /ai/text` | 文字需求 |
| `POST /ai/audio` | 语音 → ASR → 草稿（返回 `transcript` 要回填输入框） |
| `POST /ai/confirm` | 确认草稿 → 正式订单（两段式：不带 extra = 预检） |

### 7.4 知遇会员（`MerchantFissionAppApiController`）

| 接口 | 说明 |
|---|---|
| `GET /fission/withdraws` | 本店提现列表 |
| `GET /fission/withdraws/{id}` | 详情（含可打款性判断） |
| `POST /fission/withdraws/{id}/pay` | 打款（真调微信商家转账，顾客要在微信确认收款） |
| `POST /fission/withdraws/{id}/reject` | 驳回（`remark` 必填，金额退回余额） |

---

## 8. 后端接口缺口（46 屏，按模块分组）

**做法统一**：后台已有的 session 接口 → 照搬业务逻辑，新开一条 token 鉴权的 `/merchant/api/app/xxx`。**不要**让 App 去调 session 接口（鉴权不通、返回是 HTML）。**不要**把后台模板改成 JSON 双用（会打坏 PC 端）。

### A 组 · 交易与单据（P0，2 个）

| 需要的接口 | 照搬哪 | 备注 |
|---|---|---|
| `GET /app/comments` | `MerchantCommentController` 列表 | 单据第五段「评论」现在只能指向订单段 |
| `POST /app/comments/{id}/reply` | `MerchantCommentController` 回复 | 回复后状态从「待回」变「已回」 |

### B 组 · 商品与进销存（P1，11 个）

| 需要的接口 | 照搬哪 | 备注 |
|---|---|---|
| `GET /app/packages` | `MerchantOpticalPackageController` | 配镜套餐 |
| `GET /app/brands` / `POST solve` | `MerchantBrandController` | 品牌 |
| `GET /app/categories` | `MerchantCategoryController` | 分类 |
| `GET /app/inbound` | `MerchantInboundController` | 入库单列表 + 待确认 |
| `POST /app/inbound/{id}/confirm` | 同上 | 确认入库 · 上架 |
| `POST /app/inbound/{id}/reject` | 同上 | 驳回 |
| `GET /app/outbound` | `MerchantWarehouseController` | 出库（加工领用必须绑订单号，报损必须绑报损单） |
| `GET /app/inventory/overview` | `MerchantInventoryOverviewController` | 库存总览 + 低于安全库存 |
| `GET /app/stocktakes` / `POST` | `MerchantStocktakeController` | 盘点单（**后端只有 `notes`，没有 reason 列**，原因拼进 notes） |
| `POST /app/fission/verify` | `FissionService.verifyCode` | 礼包核销：**方法存在但没有任何 HTTP 端点（死代码）**，要新开 |

### C 组 · 会员与导购（P1，4 个）

| 需要的接口 | 照搬哪 |
|---|---|
| `GET /app/guide/report` | `MerchantGuideReportController`（业绩排行 + 趋势） |
| `GET /app/guide/settlements` / `POST audit` | `MerchantGuideSettlementController`（佣金结算 + 审批） |
| `GET /app/members/{id}/orders` | `MerchantMemberOrderController`（会员详情消费记录分页） |

### D 组 · 营销（P1，18 个）

全套照搬，一个都不能少——营销屏 14 项、活动中心 5 屏全部依赖：

| 模块 | 需要的接口 | 照搬哪 |
|---|---|---|
| 概览 | `GET /app/mkt/overview` | `MerchantMarketingDashboardController` |
| 优惠券 | `GET/POST /app/mkt/coupons`、`GET /app/mkt/coupons/records` | `MerchantCouponController` / `MerchantMarketingCouponController` / `MerchantMarketingCouponRecordController` |
| 秒杀 | `GET/POST /app/mkt/flash-sales` | `MerchantFlashSaleController` |
| 拼团 | `GET/POST /app/mkt/group-buys`、`GET /app/mkt/group-instances` | `MerchantGroupBuyController` / `MerchantGroupOrderController` |
| 多副折扣 | `GET/POST /app/mkt/multi-discount` | `MerchantMultiDiscountController` |
| 首单折扣 | `GET/POST /app/mkt/first-order` | `MerchantMarketingFirstOrderController` |
| 价格专区 | `GET /app/mkt/price-zones` | 后台对应模板 |
| 活动中心 | `GET /app/mkt/activities`、`POST create`、`POST audit`、`POST publish`、`GET settle` | 后台营销建单/审核/发布链路 |
| 盲盒 | `GET /app/box/pool`、`GET /app/box/records`、`POST /app/box/draw` | **开奖接口本店未实装**，屏上必须明示 |

### E 组 · 财务（P1，8 个）

| 需要的接口 | 照搬哪 |
|---|---|
| `GET /app/fin/overview` | `MerchantFinanceController`（今日实收按支付方式拆） |
| `GET /app/fin/reconcile` | 财务对账（系统 vs 平台账单，只核对不改账） |
| `GET /app/fin/bills` | 对账单（平台按月出单） |
| `GET /app/fin/paylist` | 收款明细（一种收法下谁付的） |
| `GET /app/fin/revenue` | 营收明细（来源 + 会员 + 单号） |
| `GET /app/fin/customer-consume` | 顾客消费明细 |
| `GET /app/fin/voucher/{id}` | 消费凭证 |
| `POST /app/fin/refund-apply` | 退费申请（**只发起，钱不会当场退**，后台退款管理审核通过才退） |

### F 组 · 数字员工与内容（P1，16 个）

| 需要的接口 | 照搬哪 | 备注 |
|---|---|---|
| `GET /app/ai/employee/roster` | `MerchantDigitalEmployeeController` | 13 岗位；`realized` 由「能否查到产出表」判定 |
| `GET/POST /app/ai/config` | `MerchantAiConfigController` | 密钥脱敏，**脱敏串不得回写** |
| `GET /app/ai/tasks`、`POST run`、`POST toggle` | `MerchantAiAutomationController` | 「立即执行」只跑第 1 步选题，1 次调用 |
| `GET /app/ai/monitor` | `MerchantAiMonitorController` | 只报能证伪的事，曝光回流未接 |
| `GET/POST /app/ai/members` | `MerchantAiMemberController` | 成员软停用可恢复 |
| `GET/POST /app/wx/agent` | `MerchantWxAgentController` | 群发只登记不自动执行 |
| `GET /app/content/pipeline`、`GET one`、`POST step-review`、`POST final-approve`、`POST new` | `MerchantAiPageController` / `ContentPipelineService` | 五步逐步审核；**第 5 步通过 ≠ 派发**，还有一道最终审核 |
| `GET /app/publish/tasks`、`POST retry` | `MerchantAiPublishController` | 按 `task_id` 聚合多平台行 |
| `GET /app/gate/queue` | 放行台 | 排除项计数 + 写原因，不许静默丢 |
| `POST /app/geo/inspect`、`GET /app/geo/report` | `MerchantGeoController` | 提及率/推荐率标「API 口径采样值」，成功才扣费 |

### G 组 · 店铺装修（P2，6 个）

| 需要的接口 | 照搬哪 |
|---|---|
| `GET /app/deco/templates`、`POST toggle` | 店铺模板（`lc_shop_template`，HOME/PRODUCT/EVENT，DRAFT·ACTIVE） |
| `GET/POST /app/deco/page` | 页面装修（轮播 + 分享封面 900×720 + 模块开关） |
| `GET /app/deco/media`、`POST upload` | 图片空间（`lc_store_media`，单张 5MB） |
| `GET /app/deco/config` | 店铺配置（脱敏只读；改 AppSecret/支付密钥回 PC） |

### H 组 · 系统与经营分析（P1/P2，7 个）

| 需要的接口 | 照搬哪 | 备注 |
|---|---|---|
| `GET /api/app/board/stats` | `MerchantBoardStatsController` | **经营分析唯一取数口**，10 页 80 KPI 60 面板同源 |
| `GET /app/sys/quota` | 模型充值（`lc_store_quota_model`） | 档位 A/B/C 只是标记 |
| `GET /app/sys/dict` | 后台字典配置 | P2 |
| `GET /app/sys/params` | 后台系统参数（总后台） | P2 |
| `GET /app/sys/logs` | `MerchantSysLogController` | P2，日志按天轮转 |
| `GET /app/staff/roles` | `MerchantStoreStaffController` | P2，只读 |
| `GET /app/staff/devices` | **App 和 Web 后台都没有接口** | 设备管理是演示口径，不装真 |

### I 组 · C 端承接页（P2，4 屏）

`cact` / `cgroup` / `corder` / `cpaid` 是**顾客在自己手机上看的页面**，不是店员端功能，走 `site-api`（8081）不走 merchant 鉴权：

| 需要的能力 | 归属 |
|---|---|
| 秒杀活动页（倒计时 + 库存条 + 核销门店） | site-api 新增 |
| 拼团参团页（差 N 人 + 邀请） | site-api 新增 |
| 确认订单（度数 + 锁库存 15 分钟） | site-api 新增 |
| 支付结果（核销码 / 待成团） | site-api 新增 |

**这 4 屏优先级最低，且与 App 交付分开排期**——它们是营销活动的承接端，营销活动还没上线，承接页做出来也没人用。

---

## 9. 数据真源与字段铁律

### 9.1 表速查（改前先 `SELECT` 确认，不许自造字段）

| 域 | 表 | 备注 |
|---|---|---|
| 订单 | `lc_spectacle_order` | 双字段状态机并行：`status` + `processing_status` |
| 订单明细 | `lc_order_item` | `order_id` **两条链路语义不同**（配镜单 id vs `lc_order.id`），见坑 2026-10-22-32 |
| 会员 | `lc_store_member` | 按 `store_id` 隔离；**不是** `lc_merchant_customer`（空表） |
| 用户 | `lc_user` | `phone` UNIQUE；`site_id` 是门店 |
| 商品 | `lc_merchant_product` | 门店没有自己的商品表；`need_processing` 是 `bit(1)` 三态 |
| 试戴 | `lc_tryon_record` | `converted` 默认 FALSE，成交才回写 |
| 试戴设备 | `lc_tryon_device` | — |
| 加工 | `lc_spectacle_order.processing_*` | 进度映射唯一源 `PROCESSING_STATUS_PROGRESS` |
| 售后 | `lc_store_refund` | `order_id` 走 `resolveSpectacleOrder` |
| 员工 | `lc_store_staff` | 角色四档：MANAGER / STAFF / OPTOMETRIST / GUIDE |
| 微信绑定 | `lc_staff_wx_binding` | 生产 0 条 |
| 流水线 | `lc_ai_content_pipeline` | **`lc_content_pipeline` 不存在** |
| 任务 | `lc_agent_task` | 定义行 + 执行行共用；SQL 不按门店过滤 |
| 发布台账 | `lc_ai_publish_task` | `publish_status` ∈ PUBLISHED/PARTIAL/FAILED/MANUAL/NO_PLATFORM |
| 配置 | `lc_saas_config` | `ai.*` 全族键，改前先 SELECT |
| 额度 | `lc_store_quota_model` / `lc_quota_consumption` / `lc_quota_topup` | 双账本，扣费必须原子 UPDATE |
| 提现 | 知遇会员提现（`fission/withdraws` 链路） | `remark` 必填，金额退回余额 |
| 营销 | 券/秒杀/拼团/多副折扣各自表 | 见 `MerchantCouponController` 等 |

### 9.2 订单双状态机（最容易做错的一处）

```
status（业务态）
  PENDING 待收费 → PAID 已付 / PENDING_PROCESS 待加工 → PROCESSING 加工中
  → PENDING_DELIVERY 待交付 → SHIPPED 已发货 → COMPLETED 完成 / REFUNDED 退款

processing_status（加工态，5 枚举）
  PRESCRIPTION_PENDING(10) 待确认验光单 → PENDING(20) 待加工 → PROCESSING(50) 加工中
  → QC(80) 质检完成 → READY(100) 待取货
```

三条硬规则：

1. **进度映射不许前端自己写一份**，走 `PROCESSING_STATUS_PROGRESS`，由后端落 `progress`。
2. **`READY → PENDING_DELIVERY` 的白名单**：`null` / `PROCESSING` / `PAID` / `PENDING_PROCESS`。`PENDING`（未收款）**故意不放行**。
3. **发货触发态是 `status=='PENDING_DELIVERY'`**，不是 `delivery_mode`。

### 9.3 已知脏数据（App 必须能扛，不许顺手改生产库）

| 脏值 | 数量/范围 | 界面怎么处理 |
|---|---|---|
| `lc_store_member.name` 为 NULL 或 `wx_` 开头 | 13 条里 2 条 + 历史重复 | 显示端统一走 `MemberNames`：真名 → 昵称 → 尾号XXXX → 未命名顾客 |
| `processing_status='已发货'`（中文混入英文列） | 2 条 | 显示「—」，不进状态机 |
| `status='SHIPPED'` 无对应徽章 | 2 条 | 显示「—」+ 原文，不硬套别的状态 |
| 大面积 NULL（`pickup_method` 89 / `urgent` 40 / `progress` 25） | — | **一律显示「—」，不许用 0 或占位符冒充** |
| `mini_openid` / `union_id` 全表 0 值 | 全表 | 小程序 openid 从未入库（写进了公众号 `openid` 列），推送类功能缺主键 |

### 9.4 钱链路四方对齐（规矩 239）

任何金额断言必须四方同时成立，**同事务窗口取**：

```
balance 减少量 = total_consumed 增量 = 流水 model_tokens 增量 = 该笔记账值
```

`updated_at`、守恒式、binlog 语句**都是伪证据**（JPQL 批量 UPDATE 不触发 `@PreUpdate`）。扣费必须 `UPDATE ... WHERE balance >= ?`，影响 0 行即拒绝，**不许负余额**。

### 9.5 五个「不许」

1. **不许空白开单**：任何开单必须带 `customer_id`，未建档先建会员，一步不许省。
2. **不许 App 侧置 `converted`**：它由订单创建链路回写，App 擅自置位会造成「已开单」假象与重复开单。
3. **不许显示他人试戴图 / 不许展示 `face_data`**：面部数据仅舱内设备与 PC 可见，手机屏是公共场合。
4. **不许把「未实装」写成「已上线」**：接口没通就写「暂未接入」，并在屏上说明。
5. **不许把按钮文案当枚举值提交**：坑 2026-10-22-34b，App「确认退款」曾因此 100% 失败。

---

## 10. 登录与鉴权

### 10.1 现状

App 登录是**员工账号密码**（`POST /merchant/api/app/login` → HMAC token），token 存 localStorage，`Authorization: Bearer` 传递。

C 端（顾客）登录已改为**门店公众号验证码**，方案与接口契约见 `docs/公众号验证码登录_交接文档_v1.md`，本文不重复。**注意两者不是一回事**：App 是员工身份，公众号是顾客身份，不要合并成一套。

### 10.2 token 机制

- 手写 HMAC-SHA256，零新依赖（项目无 jjwt、无 token 存储表）
- 格式 `<payload_b64>.<ts>.<hmac_b64>`
- 密钥配置项 `lenscabin.app.token-secret`，**生产目前没配，在用源码兜底值**（见 §16 P0-1）
- 拦截器 `MerchantAppAuthInterceptor` 只管 `/merchant/api/app/**`，**不碰任何现有路由**
- `/merchant/api/app/**` 必须从 `MerchantAuthInterceptor` 的 `excludePathPatterns` 里排除，否则双重校验、App 永远拿不到 401

### 10.3 登录态失效的坑（现在还是坏的）

`app.js:72` 调 `global.AppAuth && global.AppAuth.onUnauthorized()`，但 **`AppAuth` 全项目从未定义**。

结果：token 过期后接口返回 401，`Token.clear()` 执行了，页面**没有任何跳转**——店员看着一个空页面，不知道要重新登录。

**修法**：在 `app.js` 里补 `AppAuth`，401 时 `AppGo('login.html')` 并 toast「登录已过期，请重新登录」。这条属于 P1，但用户感知极强，建议随首版一起改。

---

## 11. 设计规范

### 11.1 设计 token（设计稿 `:root`，直接搬）

```css
--paper:#f4f1e9;  --paper-2:#ece8dd;  --card:#fffdf8;   /* 纸 */
--ink:#15171b;    --ink-2:#454b53;    --sub:#7c828a;  --sub-2:#a8adb4;  /* 墨 */
--line:#e2ddcf;   --line-2:#eeeae0;   /* 描边 */

--seal:#a63a2e;   --seal-soft:#f7ece8;   /* 需处理 / 售后 / 超时警示 */
--jade:#1d6b52;   --jade-soft:#e7f1ec;   /* 完成 / 已通过 */
--steel:#3f5c72;  --steel-soft:#e9eff4;  /* 进行中 */
--amber:#8f6412;  --amber-soft:#f7efdb;  /* 等待 / 已超时 */

--r-s:8px; --r-m:10px; --r-l:14px; --r-xl:20px;
--tap:44px;                              /* 触控高度下限 */
```

**配色语义**：状态用「颜色 + 中文词」双编码，**颜色只做辅助**——柜台强光下、色弱店员、打印小票上，颜色都会失效，文字不会。

**与 C 端的区别**：C 端强调色是 `#b3322a`（价格/促销），B 端 App 用 `--seal:#a63a2e`（需处理），两者不要混用。

### 11.2 版式骨架（`native.css` 已实现，直接复用）

- **sticky 顶栏 / 整页滚动 / fixed 底栏 + 安全区**（三段式）
- 平板适配：按设备宽度渲染（`useWideViewPort`），宽屏下字号与按钮同比放大
- 底栏 5 槽，中央 AI 凸起钮不占普通 Tab 位

### 11.3 三条 UI 硬规则（都是踩过坑总结的）

1. **图标一律内联 SVG，不许用 emoji**——无 emoji 字体的设备显示豆腐块 □（2026-10-19 全站踩过）。
2. **`.block` 是卡区块类名，按钮不要用 `class="btn block"`**——撞名导致白底白字完全看不见按钮（发生过 2 次）。要全宽用内联 `width:100%`。
3. **`disabled` 不许静默**：点了没反应的按钮等于死链。改用 `data-off="1"` + 保留 .45 透明 + 点击时 toast 具体原因（「订单里还没商品」「还差 4 项没勾：商品 / 规格」）。

### 11.4 空态与假数据

| 场景 | 要求 |
|---|---|
| 列表无数据 | 必须给「暂无」文案 + 下一步动作（换筛选 / 直接搜手机号），**不许留白** |
| 接口取不到数 | 显示「—」+ 原因（「接口未返回」），**不许填 0 或看起来像真的数字** |
| 演示数据 | 屏上必须标「演示口径」，不许让店员以为是真数 |
| 播放量/互动数 | **一律不显示**——回流没接，谁显示谁是编的 |

---

## 12. 工程结构与工程纪律

### 12.1 目录

```
_app_v2/
├── *.html              12 个页面（改这里 = 传静态文件）
├── app.css             公共组件样式
├── native.css          原生骨架样式
├── app.js              Token / 请求封装 / AppApi 接口表 / AppGo 跳转
└── android/            APK 壳工程（改这里 = 重编 APK）
    ├── app/build.gradle        签名、版本号、minSdk
    └── app/src/main/java/com/lenscabin/storeapp/MainActivity.java
```

### 12.2 三条会咬人的工程纪律

**① 改公共 JS/CSS 必须同步升全部页面的 `?v=` 版本串**（规矩 123）

12 个页面里 `<script src="app.js?v=…">` / `<link href="app.css?v=…">` 的版本号是**手写死**的；`AppGo()` 只给页面跳转追加时间戳，**管不到静态资源标签**。

只改 `app.js` 而不升版本 → WebView 命中缓存 → 新方法在真机上不存在 → 按钮变成 `is not a function` 死按钮。

验证方式：`typeof (window.AppApi && AppApi.新方法) === 'function'`，**不能只看浏览器能打开**。

**② 公共函数必须挂 `window`，不许各页私有**

历史事故：`uiRoot` 只在 `chat.html` 定义，`order.html` 引用 → `ERR uiRoot is not defined` → 列表完全渲染不出来。
历史事故：`F.afterSaleType` 错一处 → 售后页只渲染 64 字符。

规则：公共函数一律进 `app.js` 挂 `global.xxx`；HTML 内联 `onclick` 用的一律挂 `window.xxx`；改公共键名必须全局对账（`grep -oE "F\.[a-zA-Z0-9_]+" *.html | sort -u`），**只改一侧 = 静默崩溃**。

**③ 严格模式 IIFE 内的处理器，内联 onclick 取不到**

页面是 `(function(){ 'use strict'; ... })()`，函数不在全局作用域。内联 `onclick="foo()"` 必然 `foo is not defined`。
解法：`addEventListener` 绑定，或显式 `window.foo = foo`。

### 12.3 壳的三条不许动

1. **`LOAD_NO_CACHE` 不许改回默认**——曾只给主文档加时间戳，CSS/JS 子资源照样命中缓存，出现「服务器改了、手机上还是旧的」且新文件（`native.css`）不在旧缓存里，页面直接裸奔无样式。
2. **SSL 出错绝不 `proceed()`**——那等于关掉 HTTPS 校验，中间人替换页面就完了。
3. **站外链接交系统浏览器**——在壳里跳出去就回不来了。

### 12.4 接口封装约定（`app.js`）

```js
AppApi.xxx(params) → Promise<{success, message, ...}>
```

- 401 统一处理（现在缺 `AppAuth`，见 §10.3）
- 返回非 JSON（常见于登录页 HTML）要如实报错，不许吞
- **NULL 字段就返回 `null`**，绝不返回 0 或空串冒充——前端据此显示「—」

---

## 13. 交付节奏

### 13.1 分批（按「能不能干活」切，不按模块切）

| 批次 | 内容 | 交付判据 |
|---|---|---|
| **第 0 批（前置）** | ~~回捞生产 2 个文件（§3.4）~~（**已完成 2026-11-09**）+ 修 P0 安全两项（§16）+ 补 `AppAuth` | 生产接口冒烟全绿；伪造 token 返回 401；越权写接口返回 403 |
| **第 1 批（首版）** | P0 13 屏 + A 组 2 个接口 + 页面组织改造（分页） | 店员能用 App 完成：登录 → 找会员 → 开单 → 收款 → 加工 → 发货 → 售后 |
| **第 2 批（店长）** | P1 29 屏 + B/C/D/E/F/H 组接口 | 店长能在手机上看完经营、营销、财务、数字员工，不必回 PC |
| **第 3 批（收尾）** | P2 23 屏 + G/I 组 | 装修、系统设置、C 端承接页 |

### 13.2 规模参考（仅供排期，不是承诺）

| 项 | 数量 | 参考系数 | 区间 |
|---|---|---|---|
| 页面（64 屏，含拆分与联调） | 64 | 0.7~1.1 人日/屏 | 45~70 人日 |
| 接口（46 屏对应约 56 个端点） | 56 | 0.5~0.7 人日/个 | 28~39 人日 |
| 壳改造（如需） | 1 | — | 2~3 人日 |
| 联调与验收（24 套回归脚本 + 真机） | — | — | 15~20 人日 |
| **合计** | | | **约 90~130 人日** |

假设：一名熟悉本项目的后端 + 一名前端 + 一名能上真机验的测试。**接口是瓶颈**，前端可以并行铺页面、但不能并行造数据。

### 13.3 建议的并行方式

```
第 1 周   后端：A 组 + 把 D/E/F 组的取数 SQL 先跑通（不写 Controller）
         前端：把 64 屏拆成 6 个物理页面骨架 + 共享 screens.js
第 2-3 周 后端：B/C 组；前端：P0 13 屏接真数据
第 4 周   联调 P0 + 真机验收 + 上线（需用户正式通知）
第 5-7 周 P1 29 屏 + D/E/F 组接口
第 8-9 周 P2 + 收尾
```

---

## 14. 验收标准

### 14.1 每屏的通用验收（逐屏打勾，缺一不算完）

1. 入口可达（从 `s-all` 目录能搜到并进去）
2. 数据来自真接口（或明确标「演示」）
3. 所有可点元素有反馈（跳转 / 提交 / 明确的「未做」提示，**不许第三种「点了没反应」**）
4. 空态有文案 + 下一步
5. 接口失败有可读错误（不是 `undefined`）
6. 390px 与 360px 两种宽度无横向溢出
7. console 0 报错
8. 返回键行为正确（不是直接退出 App）

### 14.2 已有的自动化基线（可直接复用）

| 脚本 | 作用 |
|---|---|
| `_audit_app.js` | BFS 爬行全量点击审计（542 元素），比对「落屏变 / toast / DOM 变 / 焦点变」判有反馈 |
| `_tools/_shot_*.py` | 各屏 Playwright 截图 + 断言（`.workbuddy` 记录里 20+ 套） |
| `_shot_ping.js` | 芯片反馈（同值点击必须有 toast） |

**审计脚本的判据教训**：`before` 快照前必须先 `toastEl.classList.remove('on')`，否则上一个 toast 还在，下一个按钮被误判成「无反应」。另外「点击当前已选中的分页」必然无变化，属正常，不算死链。

### 14.3 上线前必须过的三条

1. **新页面带会话 curl 一遍 HTTP 码**（先 `curl -c` 登录，否则 302）
2. **真机装 APK 实测**（模拟器不算；缓存、语音、拍照都只在真机暴露）
3. **`bash scripts/pre-deploy-verify.sh` 必须 FAIL=0**

---

## 15. 部署与发版

### 15.1 页面（最常见，最轻）

```bash
# 1. 备份线上原文件（必做）
ssh lenscabin "cd /www/wwwroot/lenscabin.com/storeapp && cp xxx.html xxx.html.bak-$(date +%Y%m%d-%H%M)"

# 2. 传新文件（scp 不可用，用 cat 重定向）
ssh lenscabin "cat > /www/wwwroot/lenscabin.com/storeapp/xxx.html" < _app_v2/xxx.html

# 3. 改属主（否则 nginx 可能读不到）
ssh lenscabin "chown www:www /www/wwwroot/lenscabin.com/storeapp/xxx.html"

# 4. 验证
curl -sS -o /dev/null -w '%{http_code}' https://lenscabin.com/storeapp/xxx.html
ssh lenscabin "md5sum /www/wwwroot/lenscabin.com/storeapp/xxx.html"
```

**注意**：`scp` 在本机不可用，一律 `ssh ... "cat > 路径" < 本地文件`。Windows 写的文件传前要确认是 LF（`.sh` 必须转）。

### 15.2 接口（要发 jar）

按 `运维接入与发版规范.md` 的 Java 8 步走，关键三步不能省：

1. **类清单比对**：`unzip -l new.jar | awk '{print $4}' | grep '\.class$' | sort` 与线上 jar 做 `comm -13`，确认没有意外增减
2. **先传 `/tmp` 再落位**（不要直接覆盖运行中的 jar）
3. **健康检查**：四服务 active + 关键端点抽样 HTTP 码

**生产配置真相（2026-11-09 逐服务核过，不是推测）**：`systemd` 用的不是 jar 内置的 `application-prod.yml`，而是外挂 `/opt/lenscabin/config/` 下各自的文件。四个服务的实际取值：

| 服务（unit 名） | jar | 外挂配置 | `ddl-auto` | 来源 |
|---|---|---|---|---|
| `lenscabin-merchant` | `mod-merchant.jar` | `application-factory-prod.yml` | `update` | 文件第 16 行 **且** 命令行又传 `--spring.jpa.hibernate.ddl-auto=update`（命令行优先级最高） |
| `lenscabin-admin` | `mod-admin.jar` | `application-admin-prod.yml` | `update` | 文件第 12 行 |
| `lenscabin-api` | `mod-site-api.jar` | `application-prod.yml` | `update` | 文件第 11 行 |
| `lenscabin-tryon` | `lenscabin-tryon.jar` | `application-tryon.yml` | 未核 | 与 App 改动无关，未展开 |

**注意 unit 名是 `lenscabin-api`，不是 `lenscabin-site-api`**（后者 `systemctl cat` 为空，会误判服务不存在）。

**所以生产实际是 `update`，不是 `validate`**——仓库里 `application-prod.yml:15` 那个 `validate` 在生产**从未生效**。但这不代表可以随便加字段：JPA 自动改表是单向的、无版本记录的，会反向污染 schema（尤其是删字段/改类型时只报错不改，容易让人误以为「代码没生效」）。**新增表/列仍走显式 SQL，顺序是先 SQL 后 jar**——理由从「validate 会启动失败」改为「update 不可控、且不可回滚」，结论不变但依据要摆正。

### 15.3 APK（只有改壳才发）

```bash
# 1. 升 versionCode（不升装不上，同包名同版本号 Android 拒绝安装）
#    位置：_app_v2/android/app/build.gradle defaultConfig

# 2. 编译
cd _app_v2/android && ./gradlew assembleRelease

# 3. 产物归档（规矩 94：只留最新版，旧版归档不直接删）
#    本地：mv 旧版 _apk_archive/
#    生产：/opt/lenscabin/backup-db/apk-archive/
```

**签名必须显式声明绝对路径**（`D:/devtools/.android-home/debug.keystore`）。依赖 `signingConfigs.debug` 会让 Gradle 在 `C:\Users\...` 生成新 keystore，结果 APK **未签名**，Android 拒绝安装。

---

## 16. 已知缺陷（上线前必修）

按严重度排序。**P0 两条不修不许放量。**

### P0-1 令牌签名密钥仍用源码兜底值（可伪造店长身份）　→ ✅ 已修（2026-11-09，未发版）

- **现状**：`MerchantAppTokenService.java:147-148` 仍是 `tokenSecret.isBlank() ? "lenscabin-app-token-fallback-secret" : tokenSecret`；生产 `/opt/lenscabin/config/application-factory-prod.yml` **没有** `lenscabin.app.token-secret`，systemd 也没传 env。
- **危害**：任何拿到仓库的人都能本地算一个 HMAC，当店长调生产接口。叠加 P0-2（写接口无角色校验），可直达提现打款（真调微信商家转账）。
- **修法**：① 源码删兜底值，没配置就 `fail-fast` 启动失败；② 生产配置 32 位随机串；③ 换密钥会让所有已登录店员掉线，**选闭店后做并提前通知**。
- **已落地改动**：`MerchantAppTokenService` 删掉兜底串，新增 `@PostConstruct initSecret()`——
  `spring.profiles.active` 含 prod 且密钥为空/少于 32 字符/等于历史兜底串时**直接抛异常让启动失败**；
  非生产 profile 生成进程内随机密钥并告警（本地开发不受阻塞，但重启即失效）。
- **发版前置（顺序不能错）**：先在 `/opt/lenscabin/config/application-factory-prod.yml` 加
  `lenscabin.app.token-secret: <openssl rand -base64 32 的输出>`，**再**放 jar。反之服务起不来。
  已知代价：新密钥生效后**所有已登录店员令牌立即失效**，需重新登录——按第 3 条，选闭店后做。

### P0-2 写接口零角色校验　→ ✅ 已修（2026-11-09，未发版）

- **现状**：`MerchantAppWriteController` 里 `MANAGER` 出现 **0 次**；`MerchantFissionAppApiController` **0 次**。只有 `MerchantAppReadController` 有 1 处（认领试戴时判断是否店长）。
- **危害**：任一普通店员（甚至被伪造的 token）可调：提现打款、退款审核、发货、改加工工费。
- **修法**：按接口定权限表——打款/退款审核/改价/改工费 → 仅 MANAGER；发货/加工推进 → MANAGER + STAFF；开单 → 全体。拦截器统一校验，返回 403 + 可读文案。
- **已落地改动**：新增注解 `@RequireAppRole(Level)`（`com.lenscabin.merchant.security`）+ `AppRoleGuard`，
  在 `MerchantAppAuthInterceptor` 里统一校验（403 + `{"success":false,"code":403,"message":"…"}`）。
  分级：`MANAGER` = MANAGER / STORE_ADMIN / FACTORY_ADMIN / OWNER；`OPERATOR` = 上述 + STAFF（**不含 GUIDE 导购**）。
  已标注：`refund/audit`、`outsource`、`processing/params`、`fission/withdraws/{id}/pay`、`fission/withdraws/{id}/reject` → MANAGER；
  `ship`、`processing/assign` → OPERATOR；开单/验光单/改密/AI 开单 → 登录即可（不标注）。
  选注解而非路径匹配的理由：路径匹配对尾斜杠与路径变量敏感，**匹配不上就是静默放行**，安全闸门不能有这种失败模式。
- **未纳入本轮**：`/products/quick-create` 仍对全体开放。它不涉钱，但「谁能建商品」属业务口径，需产品确认后再定档，避免误伤导购建框流程。

### P1-1 release 包仍开着 WebView 调试　→ ✅ 已修（2026-11-09，需重打 APK）

`MainActivity` 里 `WebView.setWebContentsDebuggingEnabled(true)` 未用 `BuildConfig.DEBUG` 包裹 → release 包也能 `chrome://inspect` 读 token。改一行即可。

### P1-2 `AppAuth` 未定义，401 不跳登录　→ ✅ 已修（2026-11-09，需发静态文件）

见 §10.3。补上即可。
- **已落地改动**：`app.js` 新增 `AppAuth`（导出为 `window.AppAuth`）：401 → 清 token → 跳
  `login.html?ret=<当前页>`，带并发去重（多个请求同时 401 只跳一次）与登录页自保护（避免死循环）。
  `login.html` 支持 `?ret=` 回跳，并只接受「同目录 .html 文件名」，挡掉 `?ret=https://evil.com` 这类开放重定向。

### P1-3 分页是假的　→ ✅ 已修（2026-11-09，未发版）

**原状**：`MerchantAppReadController` 三处 `all.subList(from, to)`——全表拉进内存再切。`/members` 每次搜索还会把全店订单再拉一遍。数据量上来后接口会拖死 App。

**已落地改动**（返回结构 `success/total/page/size/list` 一字未改，前端不需要动）：

| 接口 | 改法 |
|---|---|
| `GET /orders` | `status / processingStatus / keyword / id` 全部下推成 SQL 条件，`findAll(Specification, Pageable)` 只取当前页。keyword 用 `LOWER(col) LIKE` 显式复刻原 `toLowerCase().contains()`，并转义 `% _`（原来搜「_」是字面匹配，直接拼 LIKE 会变通配符） |
| `GET /tryon-records` | `storeId + guideId is null` 走 Specification 分页 |
| `GET /processing` | 基础范围（含「排除 SHIPPED/已发货」）做成 Specification；分组 counts 与 outsourcedCount 改独立 count 查询 |
| `GET /members` | 排序用的「最近下单时间」不再拉全店订单，只查本轮匹配到的顾客手机号对应订单（>200 个手机号时退回全量） |

- `SpectacleOrderRepository` / `TryonRecordRepository` 加 `JpaSpecificationExecutor`（纯增量接口，既有方法一个没动，另三个仓储早有先例）。
- 分页参数统一走 `pageRequest(page, size, sortField)`：`size<=0 → 20`、`size>500 → 500`、`page<0 → 0`，排序固定 `createdAt desc, id desc`（只按时间排时同秒订单翻页会重复/漏条）。
- **上限取 500 有依据**：开单页 `order.html` 用 `size=500` 一次拉本店全部历史算「该客历史成交价」，夹小会静默截断。已知遗留：门店总单量破 500 后那份历史价本身会漏，届时应改成按手机号+商品精确查，不要继续放大 size。
- **顺带修掉一个口径 bug**：`/tryon-records` 的顶部三格统计（今日/7日/未分配）原来基于**已按 `unassignedOnly` 过滤后**的列表计算，勾了「只看未分配」后前两格会退化、未分配数恒等于 `total`。改分页后必须独立 count，顺势改成全店口径。

**验证**：`mvn -o -pl mod-merchant -am -DskipTests compile` 通过（本机 JDK17）；运行时行为待发版后按 §16 验收清单回归。

### P2-1 工作台「已开发」与「设计稿」双轨

线上 12 页与设计稿 64 屏是两套交互（不同底色、不同底栏、不同返回逻辑）。改造期间须明确「哪一版是正版」，不要让店员在两套之间来回跳。**建议新页面新开目录，整体切换，不做新旧混跑。**

### P2-2 `records.html` 有已过时的「暂未接入」文案　→ ✅ 已修（2026-10-21，早于本文档建立）

`records.html` 的「顾客档案暂未接入」占位文案在 2026-10-21 就已清掉，当前磁盘版本（`_app_v2/records.html`，第 335 / 469 行）已是说明注释 + 真实渲染逻辑：顾客卡按 `/members` 数据出，空结果给明确空态文案，不留白。本文档 2026-11-08 建立时把它当未修项记录属核对遗漏，现已按实际代码订正。

---

## 17. 风险清单

| 风险 | 触发条件 | 应对 |
|---|---|---|
| 接口做不完 / 后端排不上人 | 前端 64 屏先铺完 | 页面按接口批次解锁，**不许先用假数据糊**，否则验收全返工 |
| 设计稿被当 UI 稿切图 | 外包按纯前端报价 | 报价前必须读 §8；46 屏没接口，工期至少按 §13.2 翻倍 |
| 门店 2/3 没公众号配置 | 登录改造后门店 2/3 用不了新登录 | 见公众号交接文档：首版主路径是「扫码关注即登录」，需产品确认 |
| 真机缓存导致「改了没生效」 | 只改 `app.js`/`app.css` 不升 `?v=` | 规矩 123；验证用 `typeof AppApi.xxx === 'function'` |
| APK 签名丢失 | 换了开发机 / 没带 keystore | keystore 在 `D:\devtools\.android-home\debug.keystore`，交接时**单独交接** |
| 数据被改坏 | App 侧擅自置 `converted` / 改 `processing_status` | §9.5 五个不许；写接口必须校验「该改的字段真改了」 |
| 生产被当测试环境 | 直接改生产静态文件不备份 | 每次改动先 `cp xxx.html.bak-日期`；生产写库必须留快照 + 还原语句 |

---

## 18. 附录

### 18.1 命令速查

```bash
# SSH（config 已配 8036 + 密钥，禁显式 -i）
ssh lenscabin

# 看线上 App 目录
ssh lenscabin "ls -la /www/wwwroot/lenscabin.com/storeapp/"

# 看线上文件指纹（判断线上跑的是哪版）
ssh lenscabin "cd /www/wwwroot/lenscabin.com/storeapp && md5sum *.html *.css *.js"

# 拿线上文件回本地
ssh lenscabin "cat /www/wwwroot/lenscabin.com/storeapp/chat.html" > _app_v2/chat.html

# 接口冒烟（先登录拿 token）
curl -sS -X POST https://lenscabin.com/merchant/api/app/login \
  -H 'Content-Type: application/json' \
  -d '{"username":"...","password":"..."}'
curl -sS https://lenscabin.com/merchant/api/app/todo -H "Authorization: Bearer $TOKEN"

# 编译 merchant（本机 JDK 只能是 D:\devtools\jdk）
mvn -o -Pprod -DskipTests -pl mod-merchant -am package
```

### 18.2 名词

| 词 | 含义 |
|---|---|
| 试镜舱 | iPad 线下机（`tryon.html` + 小程序码），顾客侧 |
| 店员端 App | 本文对象，安卓 WebView 混合壳 + 12 页 |
| 知遇会员 | 297 会员体系（只奖励直推、无间推） |
| 数字员工 | 13 个岗位 Agent，AI 会话面 + 管理面 |
| 放行台 | 内容/视频/发货三线的人审队列，**签字 ≠ 发出** |
| 形态 N/L/R/S | 原生 / 列表+轻编辑 / 只读看板 / 扫码拍照 |
| `converted` | 试戴记录是否已开单，**只由订单链路回写** |

### 18.3 交接时必须一并交付的东西

- [ ] 本文档 + `LensCabin全端设计文档.md` + `规矩文档.txt` + `踩坑日志.md`
- [ ] `_app_full_preview.html`（64 屏原型，验收基准）
- [x] 生产回捞后的 `_app_v2/`（含 11-03 的 `chat.html` / `app.js`，2026-11-09 已回捞对齐，md5 见 §3.4）
- [ ] `_app_v2/android/` 工程 + **keystore 与密码**（单独渠道交付，不进 git）
- [ ] 生产 SSH 接入（走 `运维接入与发版规范.md` 的密钥申领流程，**不要复制现成私钥**）
- [ ] 后台账号一个（能看 merchant 8090 的完整菜单，对照后台做接口）
- [ ] 本文 §16 的 6 条缺陷清单，作为首批工单

### 18.4 维护记录

| 日期 | 变更 | 执行者 |
|---|---|---|
| 2026-11-08 | 建立（基线：生产 12 页实测 + `_app_full_preview.html` 64 屏 + 34 个接口） | — |
| 2026-11-09 | ① 回捞生产 `chat.html` / `app.js` 入库，md5 对齐 `8c13596e` / `9adfbd6f`（§3.4）；② 逐服务核实 `ddl-auto`，merchant / admin / api **三个配置均为 `update`**，纠正「生产是 validate」的旧结论，并记下 unit 名是 `lenscabin-api` 非 `lenscabin-site-api`（§15.2） | — |
