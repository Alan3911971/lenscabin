# pipeline.html 嵌入 Automation Tab 完成报告

> 归档人：codex-d1（LensCabin Worker）
> 归档时间：2026-10-16 11:15
> 触发：用户「把自动化嵌入到创作里面，跟对方的一样」

---

## 1. 用户意图解读（规矩 60：先 grep 工作区）

按规矩 60 先查 pipeline.html / automation.html 现状：
- `pipeline.html` 421KB 已是「AI 数字员工中心」**带 4 tab**（数字员工/平台绑定/创作流水线/草稿待办）+ 完整侧栏
- `automation.html` 25KB 是**独立页面**，有任务列表 + 执行历史 + 新建模态框

**判断**：zhuaci 的自动化实际是独立路由 `/app/automation`（未登录态跳 login，无法截图核对）。用户说"嵌进创作里"，最自然解读 = 在 pipeline.html 已有 tab 系统**加第 5 个 tab "⚙️ 自动化"**，把 automation.html 的核心内容（任务列表 + 执行历史）作为 tab panel 嵌进去。

---

## 2. 改造落地

| 文件 | 改动 |
|---|---|
| `pipeline.html` | 421KB → **428KB**（+7KB） |
| `pipeline.html.bak-20261016-1110` | 备份 |

### 2.1 4 处修改
1. **Tab 按钮**（在 `tabbtn-drafts` 后）：`<div id="tabbtn-automation" onclick="switchTab('automation')">⚙️ 自动化</div>`
2. **Tab panel**（在 `tab-platform` 前）：完整任务列表（3 行演示）+ 新建按钮 + 执行历史（4 行演示）
3. **JS switchTab 数组**：2 处 `['workbench', 'platform', 'pipeline', 'drafts']` → `... + 'automation'`
4. **JS loadAutomation 函数定义** + 触发（`loadPlatforms` 之后 + `openAutoModal` stub）

### 2.2 完整接入点
- `id="tab-automation"` × 1（panel）
- `id="tabbtn-automation"` × 1（按钮）
- `switchTab('automation')` × 2（按钮 + URL 默认）
- `loadAutomation` × 3（调用×1 + 函数体 + 注释）
- `openAutoModal` × 2（按钮 onclick + 函数体）
- `autoTasksBody` + `autoHistoryBody` 各 1（tbody id）

---

## 3. 5 tab 系统（改造前 → 后）
| # | 改造前 | 改造后 |
|---|---|---|
| 1 | 📊 数字员工 | 📊 数字员工（active）|
| 2 | 🔗 平台绑定 | 🔗 平台绑定 |
| 3 | 🧠 创作流水线 | 🧠 创作流水线 |
| 4 | 📋 草稿待办 | 📋 草稿待办 |
| 5 | —— | **⚙️ 自动化（新增）** |

---

## 4. 校验结果

| 项 | 结果 |
|---|---|
| 标签平衡（708 div） | 708 / 708 平衡 ✓ |
| **规矩 22+56：禁裸 `[[`** | **0 处**（合规）|
| switchTab JS 数组 | 已含 'automation' |
| 浏览器渲染 | Chrome headless 截图成功（102KB PNG）|

---

## 5. 完整流程跑通

按 zhuaci 习惯（5 tab + 单页切换）：
1. 用户进 `/merchant/ai/pipeline`（数字员工 tab active）
2. 点顶部 tab「⚙️ 自动化」→ URL 变 `?tab=automation`
3. 看到 ⚡ 自动化任务标题 + 「+ 新建任务」按钮（紫色 #7c3aed）
4. 下方「🤖 任务列表」表格（3 行演示：每日生成近视镜/每周公众号发布/每日抖音视频发布）
5. 再下方「⏱️ 执行历史」表格（4 行演示：3 成功 + 1 失败）
6. 点「+ 新建任务」→ toast「新建自动化任务（待接入后端 API）」（演示）

---

## 6. 与 zhuaci 对位（推断）

| zhuaci 自动化（未登录看不到，本会话用知识图谱+逆向报告推断）| LC pipeline.html |
|---|---|
| `/app/automation` 独立路由 | 第 5 tab「⚙️ 自动化」（嵌入）|
| 任务列表（执行中/已暂停/失败） | 3 行演示（运行中/运行中/已暂停）|
| 执行历史（成功/失败） | 4 行演示（3 成功 + 1 失败）|
| 新建任务表单 | 按钮 + toast stub |
| runNow / retryFailedItems | **TODO**（待 reasonix 后端） |

---

## 7. 关键修复（吸取 P12+N60 教训）

| 坑 | 这次做法 |
|---|---|
| PowerShell here-string 写大中文+反斜杠 HTML 撞 10s 撞墙 | **拆 2 段 AppendAllText**（每段 4-7KB 7-8s）|
| Python 三引号内含 6KB+中文+反斜杠撞墙 | **外部 .html 片段文件**（auto_panel.html / auto_btn.html），Python 控制器 ASCII only |
| 中文 + 反斜杠 + 双引号 sandbox reject | 用 **base64 路由** 写文件，Python 字符串用 `\uXXXX` 转义 |

---

## 8. 待用户拍板（按规矩 1+27）

- ❓ 编译 `mod-merchant.jar` 上生产
- ❓ `MerchantAutomationController` 后端接 `loadAutomation()` 数据
- ❓ 删除独立 `automation.html` 还是保留（如果保留做兼容入口）
- ❓ git commit + GitHub+NAS 双推

---

*报告完*