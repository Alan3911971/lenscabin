# 6 个「静态判定死按钮」生产内点击实测（增量章节）

> 对象：`https://lenscabin.com/storeapp/`，账号 `li`（STAFF），生产内 Chromium headless 390×844。
> 性质：**只读**。未改生产文件、未部署、未改 `_app_v2/split/*`。除登录 POST 外所有非 GET 被 route 拦成
> `{"success":false,"message":"audit-blocked"}`。
> 证据分级：`runtime`＝生产内实跑；`served-bytes`＝从生产 HTTP 取回的实际交付字节；`inference`＝推断，已标注。

## 0 产物与复跑

| 文件 | 说明 |
|---|---|
| `_tmp_app_audit_1112/audit_dead_buttons.py` | 主脚本：7 个点击点 + 6 个对照 |
| `_tmp_app_audit_1112/audit_dead_buttons.out.txt` / `.json` | 主结果（`===JSON_BEGIN===` 包裹） |
| `_tmp_app_audit_1112/audit_dead_buttons_supp.py` / `_supp.out.txt` / `_supp.json` | 补测：`co-share@cpaid` 不可达归因 + C 端 `data-co` 全量 |
| `_tmp_app_audit_1112/audit_dead_buttons_ctrl2.py` / `_ctrl2.out.txt` / `_ctrl2.json` | 对照补测：刷新类先例 + 同页被隐藏的第三个 `data-act` |

复跑（远端）：`scp` 不可用，用 `ssh lenscabin "cat > /tmp/x" < 本地LF文件`；
`DISPLAY=:99 timeout 600 python3 /tmp/audit_dead_buttons.py`。三次实跑均 `EXIT=0`，stderr 为空。

## 1 判据（与 `/tmp/audit_me_clickables.py` 同源）

点击前后 **URL / 当前屏 id / 弹层数 / 可见文本长度 / DOM 节点数 / token / 新增请求数 / 新增 console error**
八项全不变 → `NO_EFFECT`。每项 `goto 目标页+屏 hash` 后**显式 `reload()`** 等 1.2s，点击前断言
`dirty_before`（弹层残留必须为 false）。本次 **7/7 `dirty_before=false`**，判定未污染。

另加两项防误判：
- `hit_ok`：`scrollIntoView` 后用 `document.elementFromPoint` 验证该坐标命中的就是本元素
  （被 fixed 遮罩盖住时点击落在别人身上，属另一种缺陷，不能记成「没接线」）。
- `evt.prevented`：document 冒泡阶段后挂监听读 `defaultPrevented`。**仅作旁证**，不单独支撑结论。

## 2 主结果（runtime）

| 键 | 所在页:屏 | 点击后 changed | dirty_before | verdict | 对照结论 |
|---|---|---|---|---|---|
| `gate-refresh`「自动刷新」 | `orders.html` : `#s-gate`（源码 `orders.html:93`） | `[]`（URL/屏/弹层/文本 318→318/节点 440→440/token 全不变，**新增请求 0** 、新增 error 0） | false | `NO_EFFECT` | 页/屏级活体对照 ✅：同屏「去流水线重跑」`data-go=pipe` 点击后 `s-gate→s-pipe`（`HAS_EFFECT`）→ 点击层活着，只这条没接线。同类动作先例 ✅：`bana-refresh`（经营分析「刷新」）点击后有处理器并发出 1 个请求 `/merchant/api/app/board/stats`。等价入口 ❌：无 |
| `gate-void`「作废该条」 | `orders.html` : `#s-gate`（`orders.html:118`，`data-no-old="PL-1112"`） | `[]`（同上，**请求 0**、error 0） | false | `NO_EFFECT` | 页/屏级活体对照 ✅（同上，跳到 `s-pipe`）。等价入口 ❌：全站仅此一处「作废」 |
| `mf-rule`「规则模式」 | `biz.html` : `#s-mktflow`（`biz.html:148`） | `[]`（文本 375→375、节点 2581→2581、**请求 0**） | false | `NO_EFFECT` | 屏级对照 ❌ **整屏 inert**：同屏步骤条 `[data-mfstep="2"]` 点击同样 `NO_EFFECT`（`s-mktflow` 不变、请求 0）。同页同类先例 ✅：`#s-cash` 的 `cash-rule` 点后文本变化（`HAS_EFFECT`）。等价入口 ❌：无 |
| `co-share`「邀请好友参团」 | `cgroup.html` : `#s-cgroup`（`cgroup.html:49`） | `[]`（文本 688→688、节点 102→102、**请求 0**） | false | `NO_EFFECT` | 页级活体对照 ✅：同页 `data-back` 点击后 URL/屏/节点/请求全变（`HAS_EFFECT`）→ 点击委托层活着。整页无业务接线（见 §4）。等价入口 ❌：全站无第二个分享/邀请按钮 |
| `co-solo`「单独买 ¥699」 | `cgroup.html` : `#s-cgroup`（`cgroup.html:70`） | `[]`（同上） | false | `NO_EFFECT` | 同上；另同页 `data-co="order\|GROUP"`（参团 ¥399）也 `NO_EFFECT` → 底部操作条两个按钮都没接线。等价入口 ❌ |
| `co-share`「邀请 1 位好友成团」 | `cpaid.html` : `#s-cpaid`（`cpaid.html:72`） | `[]`；但元素 **0×0**、`offsetParent=null`、命中测试落在 `DIV.topbar` | false | **`OCCLUDED`（实为结构性隐藏，非遮挡）** | 根因：父容器 `<div id="cpGroup" style="display:none">`。强制 `e.click()`（绕过可见性）仍 `NO_EFFECT`、请求 0 → **双重：默认不可达 + 即使显示也无处理器**。等价入口 ❌ |
| `co-shop`「更换(门店)」 | `cact.html` : `#s-cact`（`cact.html:49`） | `[]`（文本 587→587、节点 100→100、**请求 0**） | false | `NO_EFFECT` | 页级活体对照 ✅：同页 `data-back` 有效。整页无业务接线。等价入口 ❌：门店切换全站仅此一处 |

**共同事实**：7/7 点击点 `新增请求 = 0`、`新增 console error = 0`、`native dialog = 0`。
→ 不存在「接口报错/403/权限不足被吞」这一层，**点击根本没有发起任何请求**；
`evt.delivered=1 且 prevented=false` 说明事件实实在在冒泡到了 document，只是没有任何处理器认领它。

**元素形态**（runtime 实测尺寸）：`gate-refresh` 50×34、`gate-void` 82×36、`mf-rule` 50×34、
`co-share@cgroup` 358×52、`co-solo` 174×42、`co-shop` 44×26 —— 6 个全部 `cursor:pointer`、
`disabled=false`、`display` 正常。也就是**看着能点、手指也点得到，就是没反应**；
与 `page-me.js` 那三条 `cursor:default` 的 `permRow()` 是相反的外观、相同的结果。
只有 `co-share@cpaid` 是 0×0（父容器 `#cpGroup` 隐藏）。

## 3 处理器存在性（served-bytes，非推断）

从生产取回 5 个页面引用的全部 `<script src>`（16 个标签、去重后 11 个 JS 文件），
逐字节数 6 个键的出现次数：

| 页面 | `data-act` 清单（生产 HTML） | 6 个键在全部 JS 中的出现次数 |
|---|---|---|
| `orders.html` | `dt-more` / `gate-refresh` / `gate-void` | **0** |
| `biz.html` | `bana-refresh` / `mf-rule` / `cash-rule` | **0** |
| `cgroup.html` | `co-share` / `co-solo` | **0**（该页只引 `screens.js`） |
| `cpaid.html` | `co-share` | **0**（同上） |
| `cact.html` | `co-shop` | **0**（同上） |

`screens.js` 的 click 委托只认 `[data-back]` 与 `[data-go]`（源码 83–101 行），**不处理 `[data-act]`**；
`data-act` 必须由各页 `page-*.js` 自己认领。这 6 个键没有任何文件认领。

## 4 `data-co` 全量实测：C 端承接页整页无接线（runtime，补测）

| 元素 | 可见性 | 点击后 | verdict |
|---|---|---|---|
| `cpaid` 再逛逛 `data-co="again"` | 175×42 可见 | 全不变、请求 0 | `NO_EFFECT` |
| `cgroup` 参团 ¥399 `data-co="order\|GROUP"` | 175×42 可见 | 全不变、请求 0 | `NO_EFFECT` |
| `cact` 立即抢购 `data-co="order\|FLASH"` | 277×42 可见 | 全不变、请求 0 | `NO_EFFECT` |

`cact/cgroup/cpaid/corder` 四页均只引 `screens.js`，无任何 `page-*.js`；`data-co` 在生产 JS 里同样 0 引用。
→ C 端承接页除 `data-go`（screens.js 跳转）与 `data-back`（history.back）外，**没有任何业务行为**。

## 5 可达性（决定「算不算缺陷」）

| 屏 | 入口 | 状态标注 | 结论 |
|---|---|---|---|
| `#s-gate` | `biz.html:1297`「放行台」`data-go="gate"`（`#s-all` 目录内） | 无 `dgbar`；且 `gate` 在 `page-biz.js` 的 **READY 白名单**内（不置灰、不拦点击） | 用户能从目录直接进来，进来后「自动刷新」「作废该条」都是死的 → **属真缺陷类** |
| `#s-mktflow` | `ai.html:270`「发起一轮 AI 营销」`data-go="mktflow"` | 自带 `dgbar data-batch="3"`「设计稿数据 · 第 3 批上线」；`mktflow` 在 BATCH3 | 与批次标注一致 → 死按钮可解释，但整屏 inert 范围比「一个按钮」大 |
| `#s-cact` / `#s-cgroup` / `#s-cpaid` | 无 App 内入口（C 端承接页，靠链接/扫码进） | `dgbar data-batch="4"`「设计稿 · 未开放」×3 | 整体未开放，`data-co` 全无接线与标注一致 |

`inference`：`#s-gate` 被列进 READY 的判据是「内容由 `page-*.js` 在 `screen:enter` 时渲染」，但
`page-orders.js` 全文 0 处 `gate` —— 屏内 26/26/0、`PL-1112`、`SO20261108190312` 之类数字都是 HTML 写死的。
这条与本轮 6 键同源（入口治理口径不一致），但它的修法属你的决定范围，本节只记事实。

## 6 对照的严格定义与本轮取舍

- **页/屏级活体对照**（本轮 5 项 `HAS_EFFECT`：`C-gate-nav`→`s-pipe`、`C-cash-rule`、`C-cgroup-back`、
  `C-cact-back`、`C-cpaid-go`→`s-mktc`）：证明「同一页/同一屏里别的点击有效」，从而把「整页脚本挂了」
  与「这一个按钮没接线」分开。`C-mktstep` 是唯一的 `NO_EFFECT` 对照，正是它证明 `#s-mktflow` 整屏 inert。
- **同类动作先例**（`bana-refresh` 有处理器并发出 `/board/stats`；`cash-rule` 点后有文本变化）：证明
  「刷新」「规则」这类动作本站在别处是能做的，排除「平台不支持」。
- **等价入口**（同一功能在别处有可用入口）：严格按此定义，**6 个键全部为「无等价对照」**——
  「作废」「邀请/分享」「更换门店」「单独买」全站仅此一处，`gate-refresh` 也没有第二个放行台刷新入口。
  故不能归因为「接口坏了」，只能归因为「没有接线」。

## 7 仍然没覆盖的边界

1. 未验证真机 WebView（本轮是生产内 Chromium；`CustomEvent`/`closest` 在旧 WebView 的差异未测）。
2. `#s-gate` 的「放行/驳回」列表（`#gateList`）由谁填充未追（`page-orders.js` 无 `gate`，推定为纯静态）。
3. `co-share@cpaid` 的 `#cpGroup` 是否有任何代码在拼团态下 `display:block`（生产 JS 里 0 引用 → 推定永不显示，
   未穷举内联脚本，`cpaid.html` 内联脚本只有 `window.__APP_DEFAULT__`）。
4. 店长（MANAGER）账号未复测这 6 个键——但它们零请求，与角色无关。
5. 未测 `#s-gate` 从目录进入后按返回键、再进入的状态恢复（属 popstate 议题，上一轮已单独覆盖 33/33）。

## 8 标记（只标「建议修复」，不含修法）

按「`NO_EFFECT` 且无等价对照」这条规则，7 个点击点全部命中。但它们的**归口不同**，分两类交你决策：

**A. 白名单与实现不一致 → 建议修复（用户可从 App 内正常进入）**
- `gate-refresh`（`orders.html:93`，`#s-gate`）
- `gate-void`（`orders.html:118`，`#s-gate`）
  理由：`#s-gate` 的入口在 `biz.html:1297`「放行台」，且 `gate` 在 `page-biz.js` READY 白名单里不置灰，
  用户点进去看到按钮是 `cursor:pointer`，点两下都没反应；同页另两个 `data-act`（`dt-more`）已被显式隐藏，
  说明这一页的处置习惯是「不做就隐藏」，而这两条漏了。

**B. 与批次标注一致 → 建议只在验收表里标注，不当期修复**
- `mf-rule`（`biz.html:148`，`#s-mktflow`，屏自带「第 3 批上线」；且整屏 inert，同屏步骤条也无反应）
- `co-share@cgroup`（`cgroup.html:49`）、`co-solo`（`cgroup.html:70`）、`co-shop`（`cact.html:49`）
  —— 三页均带 `dgbar data-batch="4"`「设计稿 · 未开放」，且 `data-co` 三个可见按钮一并无接线（§4）
- `co-share@cpaid`（`cpaid.html:72`）—— **不可达**：父容器 `#cpGroup` 为 `display:none`，元素 0×0；
  强制派发 click 也无反应。属结构性隐藏，建议单独记为「默认不可达」，不要与「死按钮」混为一类。

修法（是否接线、是否改为隐藏、是否降级标注）都留给你定，本节不做建议。
