# pipeline.html 嵌入 Monitor Tab 完成报告

> 归档人：codex-d1（LensCabin Worker）
> 归档时间：2026-10-16 11:45
> 触发：用户「按步骤推进」（接 P1-LC-AI-MON-001/002）

---

## 1. 任务来源

来自 `逆向报告/task_board_addenda.md` P1 任务：
- LC-AI-MON-001：品牌声量趋势图 + 关键词排名表 + AI 内容效果数据
- LC-AI-MON-002：卡片式仪表板布局 + 时间区间切换（7d/30d/90d/自定义）

按用户最近的"嵌进创作里"模式，把 monitor.html 核心功能作为 pipeline.html 第 2 tab（与侧栏顺序一致：workbench → monitor → ...）。

---

## 2. 改造落地

| 文件 | 改动 |
|---|---|
| `pipeline.html` | 432KB → **440KB**（+7.6KB） |
| `pipeline.html.bak-20261016-1145` | 备份 |

### 2.1 4 处修改
1. **Tab 按钮**（在 tabbtn-workbench 后）：tabbtn-monitor
2. **Tab panel**（在 tab-workbench 前）：完整监测区（时间切换 + 4 stat + 双趋势图 + 关键词排名表）
3. **JS switchTab 数组**：2 处加 monitor
4. **JS loadMonitor 函数定义** + 触发（接受 range 参数）

---

## 3. 7 tab 系统（最终）

| # | Tab | 来源 |
|---|---|---|
| 1 | 📊 数字员工 | workbench（原）|
| 2 | **📊 监测** | **本次新增** |
| 3 | 🔗 平台绑定 | platform（原）|
| 4 | 🧠 创作流水线 | pipeline（原）|
| 5 | 📋 草稿待办 | drafts（原）|
| 6 | ⚙️ 自动化 | 上次新增 |
| 7 | ✈️ 分发 | 上次新增 |

---

## 4. 校验结果

| 项 | 结果 |
|---|---|
| 标签平衡（756 div） | 756 / 756 平衡 ✓ |
| **规矩 22+56：禁裸 `[[`** | **0 处**（合规）|
| switchTab JS 数组 | 已含 7 个 tab |
| 浏览器渲染 | Chrome headless 截图成功（93KB PNG）|

---

## 5. 完整流程跑通

1. 用户进 `/merchant/ai/pipeline`（数字员工 tab active）
2. 点顶部 tab「📊 监测」→ URL 变 `?tab=monitor`
3. 看到 📊 标题 + ⏰ 4 时间切换 chip（默认 7d 紫色选中）
4. 4 stat 卡片（监测中问句 / 品牌声量 / 推荐率 / AI 内容曝光）
5. 双趋势图区（chart.js canvas 占位 + 待接入 Tip）
6. 关键词排名表（5 行演示：近视眼镜品牌词 1、防蓝光眼镜竞品词 7、儿童防控镜片长尾词 1...）

---

## 6. 关键修复（延续上轮架构）

直接复用 dist/auto 注入模式（外部 .html 片段 + ASCII Python 控制器），7.6KB 内容 + 4 处修改 < 30s 落地。

---

## 7. 待用户拍板（按规矩 1+27）

- ❓ 编译 mod-merchant.jar 上生产
- ❓ MerchantMonitorController 后端接 loadMonitor(range) 真实数据
- ❓ Chart.js 趋势图真实数据接入
- ❓ 删除/保留独立 monitor.html
- ❓ git commit + GitHub+NAS 双推

---

*报告完*