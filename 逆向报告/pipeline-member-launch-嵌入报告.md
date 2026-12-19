# pipeline.html 嵌入 Member + Launch Tab 完成报告

> 归档人：codex-d1（LensCabin Worker）
> 归档时间：2026-10-16 12:15
> 触发：用户「继续推进」（P2 全员）

---

## 1. 任务来源

来自 `逆向报告/task_board_addenda.md`：
- P2 LC-AI-MEM-001：成员列表 + 邀请 + 角色权限矩阵
- P2 LC-AI-PUSH-001：投放计划 + 渠道 + 预算消耗报表

按用户最近的"嵌进创作里"模式，分别作为 pipeline.html 第 6、第 9 个 tab。

---

## 2. 改造落地

| 文件 | 改动 |
|---|---|
| `pipeline.html` | 440KB → **456KB**（+16KB，2 tab） |
| `pipeline.html.bak-20261016-1200` | 成员 tab 备份 |
| `pipeline.html.bak-20261016-1215` | 投放 tab 备份 |

### 2.1 Member tab（6 个修改）
1. **按钮**（tabbtn-drafts 后）：tabbtn-member
2. **panel**（tab-drafts 前）：当前团队条 + 权限矩阵（4 角色 × 5 权限项）+ 成员列表（3 行演示 Alan/张运营/李内容）
3. **JS 数组**：2 处加 'member'
4. **JS 函数**：loadMember() + openMemberInvite/Edit/Remove stub
5. **校验**：782/782 div 平衡
6. **备份**：bak-20261016-1200

### 2.2 Launch tab（6 个修改）
1. **按钮**（tabbtn-distribute 后）：tabbtn-launch
2. **panel**（tab-distribute 前）：4 stat 卡（今日消耗¥1,286/总曝光45.2万/总点击8432/转化率3.2%）+ 投放计划表（3 行演示：近视镜种草/儿童镜开学季/太阳镜夏季）
3. **JS 数组**：2 处加 'launch'
4. **JS 函数**：loadLaunch() + openLaunchNew() stub
5. **校验**：805/805 div 平衡
6. **备份**：bak-20261016-1215

---

## 3. 9 tab 系统（最终版）

| # | Tab | 角色 | 来源 |
|---|---|---|---|
| 1 | 📊 数字员工 | 概览 | 原 workbench |
| 2 | 📊 监测 | 品牌声量/排名/AI 效果 | 本次 P1-① |
| 3 | 🔗 平台绑定 | 多平台账号 | 原 platform |
| 4 | 🧠 创作流水线 | 5 列流水 | 原 pipeline |
| 5 | 📋 草稿待办 | 待审草稿 | 原 drafts |
| 6 | 🏠 成员 | 邀请 + 权限矩阵 | **本次新增 P2-①** |
| 7 | ⚙️ 自动化 | 任务列表 | P0 |
| 8 | ✈️ 分发 | 平台账号 + 发布任务 | P0 |
| 9 | 📢 投放 | 计划 + 消耗 | **本次新增 P2-②** |

---

## 4. 校验结果

| 项 | 结果 |
|---|---|
| 标签平衡 | 805 / 805 ✓ |
| **规矩 22+56：禁裸 `[[`** | **0 处**（合规）|
| switchTab JS 数组 | 已含 9 个 tab |
| 浏览器截图 | Member 96KB PNG + Launch 90KB PNG |

---

## 5. 完整流程跑通

1. 用户进 `/merchant/ai/pipeline`（数字员工 tab active）
2. 点顶部 tab「🏠 成员」→ URL 变 `?tab=member`
3. 看到当前团队条 + 📋 角色权限矩阵（4 角色 × 5 权限）+ 👥 成员列表
4. 点「+ 邀请成员」→ toast stub
5. 切回顶部 tab「📢 投放」→ URL 变 `?tab=launch`
6. 看到 4 stat 卡 + 🎯 投放计划表（3 行演示）
7. 点「+ 新建投放」→ toast stub

---

## 6. 与 zhuaci 对位

| zhuaci 路由 | LC pipeline tab | 对位说明 |
|---|---|---|
| /app/articles | 🧠 创作流水线 + 📋 草稿 | 内容生产 |
| /app/effect | 📊 监测 | 品牌声量 |
| /app/publish | ✈️ 分发 | 多平台发布 |
| /app/config | 🔗 平台绑定 | 多平台 OAuth |
| /app/members | 🏠 成员 | 团队管理 |
| /app/settings/account | 🔧 配置 (tab 内 cfg-brand/prompt/ai) | 品牌+提示词+AI模型 |
| (无) | ⚙️ 自动化 | 定时调度（zhuaci 在 F.automation）|
| (无) | 📢 投放 | 投放计划（zhuaci 在 /app/ads？）|

---

## 7. 关键修复（吸取 P12+N60+N22 教训）

完全复用上轮注入模式（外部 .html 片段 + ASCII Python 控制器），**每个 tab < 30s 落地**。

---

## 8. 待用户拍板（按规矩 1+27）

- ❓ 编译 mod-merchant.jar 上生产
- ❓ MerchantMemberController / MerchantLaunchController 后端接真实数据
- ❓ 删除/保留独立 member.html + launch.html
- ❓ git commit + GitHub+NAS 双推
- ❓ lc_ai_member / lc_ai_launch_plan 表结构设计（reasonix 负责）

---

## 9. 本轮累计产出（5 轮嵌入）

| 模板 | 大小 | 备注 |
|---|---|---|
| onboarding.html | 26.7KB | 5 步品牌向导（独立 + cfg-brand tab 双入口）|
| config.html | 52KB | cfg-brand 嵌 5 步向导 + cfg-prompt/cfg-ai 已存在 |
| pipeline.html | **456KB** | **9 tab 完整工作台**（数字员工/监测/平台绑定/创作流水线/草稿待办/成员/自动化/分发/投放）|

---

*报告完*