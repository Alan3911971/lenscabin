# 门店 App 巡检 v2 · 增量补测章节（独立文件，不改动 v2 报告）

生成：2026-11-12 ｜ 执行：严过关（QA 独立复核） ｜ 账号：`li / 123123`（role=STAFF，李导购）
对象：`https://lenscabin.com/storeapp` 生产真源 ｜ 浏览器：chromium-1223 headless 390×844（生产内）

**证据等级约定**（全文严格区分）：
- `runtime` = 生产内 Playwright 真实登录 + 真实点击/深链，逐屏采集 DOM；
- `static` = 本地 `_tmp_app_audit_1112/storeapp/` 真源副本解析，**未经运行时验证**；
- `inference` = 由 runtime + static 共同推出的判断，单独标注，不当作实测。

**边界声明**：本轮只读。未改任何源码、未改页面 DOM（激活一律用 `goto` 深链或点击已存在的元素；仅 `history.pushState` 改过 history state 与 URL，未碰 DOM）、未编译、未部署、未写数据库、未提交、未调用 `present_files`。
除 `/merchant/api/app/login` 的 POST 外，所有非 GET 请求在浏览器路由层 `fulfill` 成 200 空响应，不触达后端。未使用任何其他账号。

---

## 0. 可复跑产物

| 类型 | 路径 | 说明 |
|---|---|---|
| 静态真值脚本 | `scripts/check_storeapp_variants.py` | 本地跑，产出下方 truth 文件 |
| 静态真值 | `_tmp_app_audit_1112/variants-truth.json` | `static` |
| 主补测脚本 | `_tmp_app_audit_1112/audit_extra_variants.py` | 远端跑，覆盖 A/B/C 三块 |
| 主补测输出 | `_tmp_app_audit_1112/variants.out.txt`、`variants.json` | `runtime`，含 `===JSON_BEGIN===` 完整 JSON |
| 第 1 轮留痕 | `_tmp_app_audit_1112/variants-run1.json` | 判据修正前的结果，供对照复核 |
| 路径对照脚本 | `_tmp_app_audit_1112/audit_ertab_paths.py` | 远端跑，`data-ertab` 三路径专项 |
| 路径对照输出 | `_tmp_app_audit_1112/ertab-paths.out.txt`、`ertab-paths.json` | `runtime` |

复跑（Git Bash）：
```bash
cd /d/workspace-java/lenscabin-platform
python scripts/check_storeapp_variants.py
ssh lenscabin "cat > /tmp/audit_extra_variants.py" < _tmp_app_audit_1112/audit_extra_variants.py
ssh lenscabin "cat > /tmp/audit_ertab_paths.py"  < _tmp_app_audit_1112/audit_ertab_paths.py
ssh lenscabin "cd /tmp && DISPLAY=:99 python3 /tmp/audit_extra_variants.py" > _tmp_app_audit_1112/variants.out.txt 2>&1
ssh lenscabin "cd /tmp && DISPLAY=:99 python3 /tmp/audit_ertab_paths.py"  > _tmp_app_audit_1112/ertab-paths.out.txt 2>&1
```
两次主脚本实跑耗时均 2m24s，登录均成功（`has_token=true`），结果一致。

---

## 1. 覆盖数 / 总数

| 项目 | 覆盖 / 总数 | 证据 |
|---|---|---|
| EXTRA 参数变体（主理人清单） | **35 / 35** | `runtime`，`variants.json` |
| 清单 ↔ 真源交叉核对 | **35 / 35 完全一致**，缺失 0、多出 0 | `static`，`variants-truth.json` |
| 参数被 `screens.js` 正确传入 `__screenParams` | **35 / 35**，丢失 0 | `runtime`，`variants_param_not_carried=[]` |
| READY 屏深链 + 单步 `popstate` 返回 | **33 / 33** | `runtime` |
| 首页经营雷达格数 | **6 / 6** | `runtime` |
| `data-ertab` 三路径对照 | **10 case** | `runtime`，`ertab-paths.json` |

静态真值分布：home.html 12、biz.html 22、ai.html 1；按参数 seg 7、syt 7、tab 5、zt 5、ertab 4、sft 3、mktt 2、cust 1、bnat 1。
主补测激活方式：真实点击 13、深链激活 16、屏内 tab 真实点击 6。

---

## 2. EXTRA 参数变体（A 块）

### 2.1 参数链路没坏（`runtime`）
35 个变体的 `data-*` 全部被 `screens.js` 的 `paramsFrom()` 解析进 `window.__screenParams`，`hashFor()` 生成的 hash 参数也全部正确。**v2 报告覆盖缺口③「15 种 EXTRA 参数变体未覆盖」在「参数传递」这一层已闭合。**

### 2.2 但「传了」≠「生效」——子视图消费分组（`runtime`）
对落到同一屏的多个变体，比较可见文本前 200 字（`head`）与激活态标签：

| 组 | 变体数 | 不同 head 数 | 判定 |
|---|---|---|---|
| biz.html → `s-orders`（seg） | 4 | 4 | **生效**：订单 88 / 加工 61 / 评论「接口未建」/ 退款 16 |
| home.html → `s-orders`（seg） | 3 | 3 | **生效**：加工 61 / 发货 0 / 退款 16 |
| home.html → `s-staff`（sft） | 2 | 2 | **生效**：员工 667 字 / 角色 625 字 |
| biz.html → `s-discount`（tab） | 2 | 2 | **生效**：多副折扣 / 首单折扣，激活标签随之切换 |
| biz.html → `s-charge`（zt） | 5 | **1** | **不消费**：5 个入口全停「会员」子视图，417 字完全相同 |
| biz.html → `s-erp`（ertab） | 3 | **1** | **不消费**：全停「入库」，693 字完全相同 |
| biz.html → `s-sys`（syt） | 3 | **1** | **不消费**：全停「模型充值」 |
| home.html → `s-sys`（syt） | 4 | **1** | **不消费**：全停「模型充值」 |

8 组多变体中 **4 组参数改变内容、4 组不改变内容**。另有 9 条属单变体组，无法用同屏对比判定，只记录了内容摘要，不外推结论。

### 2.3 `data-ertab` 专项：三条路径都不切页签（`runtime`，新发现）
`page-erp.js` 的 `screen:enter` 处理器**读** `p.ertab`，但深链/整页重载落地时 `screen:enter` 在脚本加载前就已广播，脚本的「补一次」分支只读默认 `state.tab`（`in`），未读 `window.__screenParams.ertab`。

| 路径 | ertab 值 | `__screenParams` | 实际激活页签 | 文本长度 |
|---|---|---|---|---|
| 深链 `goods.html#s-erp&ertab=in` | in | 正确 | 入库 | 693 |
| 深链 `...&ertab=out` | out | 正确 | **仍是入库** | 693 |
| 深链 `...&ertab=stock` | stock | 正确 | **仍是入库** | 693 |
| 从 `biz.html#s-all` 跨页点「入库管理」 | in | 正确 | 入库 | 693 |
| 从 `biz.html#s-all` 跨页点「出库管理」 | out | 正确 | **仍是入库** | 693 |
| 从 `biz.html#s-all` 跨页点「库存总览」 | stock | 正确 | **仍是入库** | 693 |

对照组：`home.html#s-staff&sft=role` 深链 → 激活「角色」页签（625 字），说明 `page-staff.js` 的补渲染**读了** `__screenParams`；`home.html#s-sys&syt=dict` 深链 → 仍停「模型充值」（289 字，BATCH3 设计稿屏）。
**结论（`inference`）**：这是 `page-erp.js` 与 `page-staff.js` 补渲染实现不一致导致的**深链/跨页点击参数丢失**，用户从目录点「出库管理 / 库存总览」看到的仍是入库单，属内容错配，建议列 **P1**。
**边界**：`goods.html` 内同页 `data-go="erp"` 的动态入口在本次未渲染出来（`NO_VISIBLE_ERP_ENTRY`），「同页点击是否生效」**未验证**，不外推。

### 2.4 屏内 tab 真实点击（`runtime`）
- `sft=role`：激活标签 员工 → 角色，内容变化 ✅
- `sft=staff` / `syt=quota`：点击的是**本来就激活**的默认 tab，内容不变属预期 → 已归 `TAB_DEFAULT_NOOP`，**不计异常**（第 1 轮曾被误标）
- `syt=dict/param/log`（home.html `s-sys`）：点击后激活标签仍为「模型充值」、head 完全不变，共 3 条 `TAB_NO_SUBVIEW`。`s-sys` 属 BATCH3 设计稿屏（屏内自带「本页为排版示例」），属**静态占位 tab**，与 v2 已记录的「入口治理」根因一致，不单列新缺陷。

### 2.5 403 归因（`runtime`，证据补全）
全部 35 个变体 + 33 屏深链/popstate 中：**零条非 403 的 4xx/5xx、零条真实 JS/console 异常**。共捕获 9 个 403 接口（v2 报告只列了 5 个）：

| 次数 | 接口 |
|---|---|
| 36 | `/merchant/api/app/board/stats` |
| 5 | `/merchant/api/app/discounts` |
| 2 | `/merchant/api/app/payments?status=ALL&page=1&size=30` |
| 2 | `/merchant/api/app/price-zones` |
| 1 | `/merchant/api/app/settlements` |
| 1 | `/merchant/api/app/finance/overview` |
| 1 | `/merchant/api/app/finance/recon` |
| 1 | `/merchant/api/app/customers?page=1&size=20` |
| 1 | `/merchant/api/app/finance/revenue?source=ALL&page=1&size=30` |

新增的 4 个（`payments` / `settlements` / `finance/recon` / `customers`）所在屏的文案均写明「可能是当前账号无权查看（限店长/管理员）」，同属 MANAGER 限定 RBAC，**不是功能缺陷**。`board/stats` 的 36 次绝大多数来自目标页加载时默认屏（`s-biz`）的附带请求，不是变体本身触发，不应按 36 个缺陷计数。
**对 v2 的修订**：把「5 个 403 接口」补成「9 个」，并注明「403 全部为权限设计，零真实 HTTP 异常」。

### 2.6 已知问题复现（非新异常）
`tab=multi`（home/biz）、`tab=first`（biz）3 条落到 `s-discount`，均为 35 字 `discounts` 403 空态（「没读到折扣配置 检查网络后重试」）——是 v2 已列 P1-3 的复现，已单列 `variants_known_issue_reproductions`，未计入异常清单。

---

## 3. 深链 + `popstate`（B 块，`runtime`）

- 33/33 READY 屏均可用 `page.html#s-<key>` 深链直接激活，屏 id / `.screen.on` / 标题正确。
- **32/33 返回后完全恢复**（屏 id + 激活屏 + head 逐字一致）。
- 4 屏是「两侧都空」的空态，恢复成功：`detail`（36 字「请从单据列表点进某一单」）、`discount`（35 字，403 空态）、`pipeone`（4 字「任务」）、`recdetail`（28 字「没有指定凭证」）。
- 唯一 head 不一致：`revcust` — A=260 字 / C=310 字，`len_delta=+50`，屏 id / 标题 / hash 全部正确，差异是返回后顶部多出「本店顾客 · 0 人 · 0 单 ¥0.00 …」汇总栏。
  **判定（`inference`）**：不是「回不去」，而是**同一屏两次激活的渲染幂等性差异**——首次深链错过 `screen:enter`，`popstate` 回来时脚本已加载并补渲染了汇总栏。列 P3 观察项；汇总栏真值需在 MANAGER 账号下复测才能确认。
- 造历史记录以真实同页点击 `pushState` 为主；少数屏无同页可点入口时用 `history.pushState` 合成一条（只改 history state/URL，未改 DOM），结果中 `push` 字段逐条标注，可筛选。

---

## 4. 首页 6 格经营雷达 P2 复核（C 块）

**实测（`runtime`）**：6/6 格可见（`.radar` `radarVisible=true`），每格 `.v`=`—`、`.d`=`接口未返回`；首页加载仅 4 个 GET：`/my`、`/fission/withdraws?status=PENDING`、`/todo`、`/members`；**没有任何 KPI 接口请求、没有 403、没有 console error**。

**静态（`static`）**：`page-home.js` 第 10 行注释「经营雷达 6 格全属此类，接口未建」；第 51–60 行代码遍历 `.radar > div` 写死 `v='—'`、`d='接口未返回'`（属「接口取不到不造数」的铁律）；第 62–77 行已把「营销 / 待我审批 / 内容与到店」三个演示分组整块隐藏，但**未隐藏经营雷达**。

**结论**：v2 的 P2-1「显示『— 接口未返回』」**现象成立**，「技术错误外泄」**部分成立**（「接口未返回」确为面向店员的技术术语）；但 v2 的**归因与修复建议错误**——这不是权限/角色问题（无 403、无请求、换店长账号也拿不到，因为接口未建），而是「接口未建的占位文案用词不当 + 该区块未随演示段一起隐藏」。
**修订建议**：把 P2-1 的修复方向从「按角色隐藏无权限 KPI 位」改为「标注批次（如『第 3 批上线』）或复用现有演示段隐藏逻辑把雷达整块收起」；严重度维持 P2。

---

## 5. 异常清单与判据自审（假阳性 / 假阴性零容忍）

### 5.1 最终异常清单（以第 2 轮修正判据后为准）
| 级别 | 项 | 证据 | 性质 |
|---|---|---|---|
| P1（新） | `data-ertab` 深链/跨页点击丢失，6 个 case 全落「入库」 | `ertab-paths.json` | `runtime` + `inference` |
| P3（新，观察） | `revcust` 两次激活内容不一致（+50 字汇总栏） | `variants.json` | `runtime` + `inference` |
| P2（修订） | 首页 6 格雷达定性错误（非权限问题） | `variants.json` + `page-home.js` | `runtime` + `static` |
| 证据补全 | 403 接口 5 → 9 个 | `variants.json` | `runtime` |
| 已知复现 | `s-discount` 403 空态 ×3 | `variants.json` | `runtime` |
| 静态推断 | `data-erpseg="pend"` 不在 `screens.js` EXTRA 白名单，点击路径实测 hash 为 `#s-erp&ertab=in`（无 `erpseg`），而 `page-erp.js` 读 `p.erpseg` → 「待确认入库」筛选丢失 | 真源 + 实测 hash | `static` + `runtime`（参数丢失为实测，筛选失效为推断） |

### 5.2 第 1 轮判据假阳性（已修正，留痕 `variants-run1.json`）
| 第 1 轮 | 复核结论 | 修正 |
|---|---|---|
| 4 条 `NOT_RESTORED`（detail/discount/pipeone/recdetail） | A/C 的 screen、on、head **逐字一致**，仅因 `len>=40` 阈值把本来就空的空态屏误判 | 恢复判据改为「屏 id + 激活屏 + head 完全一致」，4/4 改判为恢复成功 |
| 6 条 `TAB_NO_CHANGE` | 2 条是点击默认激活 tab（预期）、1 条（sft=role）本来就生效、仅 3 条是设计稿屏占位 | 引入 `defaultOn` 区分 `TAB_DEFAULT_NOOP` / `TAB_NO_SUBVIEW` |
| 4 条 `HTTP_ERROR_REAL`（bills/paylist/rec/revcust） | `http_real=[]`、`console_errors=[]`，实为 `PERMISSION_403` 白名单过窄，把 `payments`/`finance/recon`/`customers` 等权限 403 误标 | 记录完整 `bad_all`；只有非 403 的 4xx/5xx 才算真实异常，未知 403 单列 `HTTP_403_UNLISTED` |

修正判据后重跑，两轮登录与变体覆盖完全一致；最终 **零真实 JS/console 异常、零非 403 的 4xx/5xx**。

### 5.3 本轮识别的假阴性（未覆盖，见第 6 节）
参数传递成功但子视图未消费的 4 组、9 条单变体组无法对比、`data-ertab` 同页点击路径未验证、运行时动态生成的 EXTRA 属性、非 GET 写操作结果分支。

---

## 6. 仍然没覆盖的边界（诚实清单，结论不外推）

1. **MANAGER / 店长账号复测**（无凭据）：403 类屏在店长视角是否正常渲染、`revcust` 汇总栏真值，均无法定性。
2. **15 个旧版独立页 400+ 可见按钮点击**（v2 已列，本轮未动）。
3. **运行时动态生成的 EXTRA 变体**：`screens.js` EXTRA 中的 `data-mid` / `data-cust` / `data-cid` / `data-kind` / `data-rid` 在静态 HTML 中无带值元素，但由 `page-members.js`、`page-tryon.js`、`page-cust.js`、`page-fin.js`、`page-cash.js` 运行时拼接生成（如 `data-mid="8"`、`data-seg="CREATED"`）。本轮 35 个变体只覆盖静态真源口径，**动态变体未覆盖**。
4. **屏内私有 `data-*`（不在 EXTRA，不参与路由）**：`data-lv` / `data-erpseg` / `data-pseg` / `data-act` / `data-pf` / `data-mkdo` 等，完整清单见 `variants-truth.json` 的 `private_data_attrs`。
5. **`data-ertab` 同页点击路径**：`goods.html` 内动态 `data-go="erp"` 入口本次未渲染（`NO_VISIBLE_ERP_ENTRY`），未验证。
6. **所有非 GET 写操作**被路由层拦成 200 空响应：「提交 / 保存 / 审核 / 打款 / 退款」的点击结果分支无证据。
7. **真机 WebView、慢网/超时、多角色、并发、深链冷启动缓存**。
8. **`popstate` 仅测单步 back**，未测多步前进/后退与跨物理页返回。
9. **9 条单变体组**无同屏对照，只记录内容摘要，不能判定参数是否被消费。

---

## 7. 对 v2 报告的合并建议（只增不删）

- 「覆盖缺口」第 ③ ④ 项可标记为**已补测**：改为「EXTRA 35 变体 35/35（参数传递全部正确，4/8 多变体组子视图生效）；READY 33 屏深链 + 单步 popstate 33/33（32 完全恢复、1 渲染差异）」。
- 「接口 403」列表由 5 个补到 9 个，并补一句「403 全部为 MANAGER 权限设计，本轮零真实 HTTP 异常」。
- P2-1 按第 4 节改写归因与修复方向。
- 新增 P1：`data-ertab` 深链/跨页点击参数丢失；新增 P3 观察项：`revcust` 渲染幂等性差异。
- 「覆盖缺口」新增第 6 节列出的 9 项，特别是运行时动态 EXTRA 变体与同页点击路径。

---

## 8. 主理人独立复核更正（2026-11-12，覆盖第 4 节 P2-1 的结论）

第 4 节的 `runtime` 现象全部属实（生产 6/6 格「— / 接口未返回」、首页仅 4 个 GET、无 KPI 接口、无 403、无 console error），但**归因与修复建议不成立**。

- 任务板 `LC-APP-HOMERADAR-1111`（2026-11-11 18:50，status=done）的 notes 明确写「`page-home.js` 经营雷达两级取数（店长 `board/stats` 门店口径 / 其他角色 `/my.performance` 个人口径）……**静态层未上传生产**」。
- 本地真源 `_app_v2/split/page-home.js` = 409 行、sha `573671b7…`，第 16-18 行注释明写「旧版被整体写死『—』并注『接口未建』——结论过期」；生产副本 = 242 行、sha `041002f1…`（即第 4 节读到的那一份）。
- 生产接口实测：`GET /merchant/api/app/my` 返回 `performance = {monthSales:2224.0, totalOrders:10, avgTicket:222.4, ...}`；导购访问 `board/stats` = 403（限 MANAGER）。⇒ 接口存在、数据存在，只是当前登录角色取不到门店口径，本地新版已用两级取数解决。
- 因此「换店长账号也拿不到，因为接口未建」「修复方向改为标注批次或隐藏雷达」两句作废。**P2-1 改判为发版落差**：不需要改代码，随同批静态层发版（`LC-APP-MOBILEFIT-1111` 同批）生效，需用户正式发版授权；发版后用店长账号看一次门店口径路径。

**同时确认 4 个 P1 是真代码缺陷、不是同类落差**：`page-erp.js` / `page-biz.js` / `page-discount.js` / `screens.js` / `page-staff.js` 五份本地与生产 sha256 完全一致；`home.html` / `biz.html` 去掉行尾 CR 后仅 4~5 行真实变化（CSS 版本号 `20261109i→20261111a`、`s-charge` 顶栏死按钮 `data-chact="rec"` 改成 `data-go="paylist"`、新增 `page-print.js`），两处 hub 的 `data-go="me"` 两边都还在。⇒ P1-1 / P1-2 / P1-3 / P1-4 需要开发修复；P2-1 等发版，两者不要混进同一修复排期。
