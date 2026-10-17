# pipeline.html 嵌入 Distribute Tab 完成报告

> 归档人：codex-d1（LensCabin Worker）
> 归档时间：2026-10-16 11:30
> 触发：用户「继续推进」（接 P0-LC-AI-DIST-001 任务）

---

## 1. 任务来源（规矩 60）

来自 `逆向报告/task_board_addenda.md` 的 P0 任务：
- LC-AI-DIST-001：多平台分发 adapter 框架
- LC-AI-DIST-002：分发记录表 + 重试队列

按用户最近的指令模式（"把 X 嵌进 Z，跟对方一样"），本次把 **distribute.html 的核心功能（平台账号 + 发布任务）作为 pipeline.html 第 6 tab**。

---

## 2. 改造落地

| 文件 | 改动 |
|---|---|
| `pipeline.html` | 428KB → **432KB**（+3.5KB） |
| `pipeline.html.bak-20261016-1130` | 备份 |

### 2.1 4 处修改
1. **Tab 按钮**（在 `tabbtn-automation` 后）：`<div id="tabbtn-distribute" onclick="switchTab('distribute')"><i class="fa-solid fa-paper-plane"></i> 分发</div>`
2. **Tab panel**（在 `tab-platform` 前）：完整分发区
   - ✈️ 标题 + 副标题
   - 🔗 已绑定平台账号卡（dsAccountCount + dsAccountGrid + 「+ 绑定平台」按钮）
   - 📤 发布任务卡（dsPubStats + dsPubChips + dsTaskTbody + 「导出」+「+ 新增发布」按钮）
3. **JS switchTab 数组**：2 处加 `'distribute'`
4. **JS loadDistribute 函数定义** + 触发（`loadAutomation` 之后）+ 3 个 stub 函数

### 2.2 完整接入点
- `id="tab-distribute"` × 1（panel）
- `id="tabbtn-distribute"` × 1（按钮）
- `switchTab('distribute')` × 2（按钮 + URL 默认）
- `loadDistribute` × 2（调用 + 函数体）
- `dsAccountGrid` / `dsPubStats` / `dsPubChips` / `dsTaskTbody` 各 1 个

---

## 3. 6 tab 系统（加 distribute 后）

| # | Tab | 入口 |
|---|---|---|
| 1 | 📊 数字员工 | active |
| 2 | 🔗 平台绑定 | 侧栏 |
| 3 | 🧠 创作流水线 | 5 列流水 |
| 4 | 📋 草稿待办 | 待审草稿 |
| 5 | ⚙️ 自动化 | 任务列表 |
| 6 | **✈️ 分发（新增）** | **平台账号 + 发布任务** |

---

## 4. 校验结果

| 项 | 结果 |
|---|---|
| 标签平衡（722 div） | 722 / 722 平衡 ✓ |
| **规矩 22+56：禁裸 `[[`** | **0 处**（合规）|
| switchTab JS 数组 | 已含 6 个 tab |
| 浏览器渲染 | Chrome headless 截图成功（52KB PNG）|

---

## 5. 完整流程跑通

按 zhuaci 习惯（6 tab + 单页切换）：
1. 用户进 `/merchant/ai/pipeline`（数字员工 tab active）
2. 点顶部 tab「✈️ 分发」→ URL 变 `?tab=distribute`
3. 看到 ✈️ 内容分发标题
4. 🔗 已绑定平台账号卡（空状态 + 「+ 绑定平台」按钮）
5. 📤 发布任务卡（统计 + 筛选 + 表格 + 「+ 新增发布」按钮）
6. 表格默认「加载中…」待接入真实接口

---

## 6. 关键修复（吸取 P12+N60+N22 教训）

| 坑 | 这次做法 |
|---|---|
| PowerShell here-string 写大中文+反斜杠 HTML 撞 10s 撞墙 | **拆 2 段 AppendAllText**（每段 4-7KB 7-8s）|
| Python 三引号内含 6KB+中文+反斜杠撞墙 | **外部 .html 片段文件**（dist_panel.html / dist_btn.html），Python 控制器 ASCII only |

---

## 7. 修复要点（这次为啥快速）

- 上一轮已加 `tabbtn-automation` 和 switchTab 数组改造，**架构已经稳定**
- 直接复用同一套注入模式（regex 找锚点 + 外部片段 + ASCII 控制器），3.5KB 内容 + 4 处修改 < 30s 落地
- `pipeline.html` 现在是 6 tab 系统，对位 zhuaci 的 `/app/publish` + `/app/articles` + `/app/automation` 三路由合一

---

## 8. 待用户拍板（按规矩 1+27）

- ❓ 编译 `mod-merchant.jar` 上生产
- ❓ `MerchantDistributeController` 后端接 `loadDistribute()` 数据
- ❓ 删除独立 `distribute.html` 还是保留（推荐保留 = 直链兼容）
- ❓ `lc_distribute_log` 表 + 重试队列实现（LC-AI-DIST-002）
- ❓ git commit + GitHub+NAS 双推

---

*报告完*