# 发版记录 · 2026-11-02 15:47 · AI 数字员工中心 Agent Ops 控制台改版

## 基本信息

| 项 | 值 |
|---|---|
| 服务 | lenscabin-merchant（mod-merchant） |
| 变更类型 | java（纯前端模板改动，Java 类零变化） |
| 包 | `mod-merchant/target/mod-merchant-1.0.0-SNAPSHOT.jar`，98,199,332B，sha256 `9484802f393fbd1080decbaec7e63a35d6acc55db1bbb941837a6ab79fc73af3` |
| git | `b715aae` |
| 部署时间 | 2026-11-02 15:47:53（DEPLOY_TS=20261102-154753） |
| 部署方式 | /tmp 校验 → 落位 → `bash /opt/lenscabin/deploy_merchant.sh`（自带备份） |
| 回滚点 | `/opt/lenscabin/backup/mod-merchant.jar.bak-20261102-154753`（98,181,382B，即 09:18 版） |
| 批准人 | 用户（「开发阶段，正常部署」，明确解除发布窗口约束） |

## 变更内容

`templates/merchant/ai/workbench.html` 428 → 1443 行：
- 主体改为 Agent Ops 控制台（左栏真名册 + 右栏逐岗工作流/拓扑/流水线/派单树/RUN LOG/PENDING/结论）
- 全部走真接口：`/profiles` `/roster` `/run` `/task/{id}`（4 轮询上限 120×2500ms 保留），零假数据
- 新增 5s 只读巡检（`/roster` lastRunAt 变化 = 真实完成信号 → 闪绿 + 音效，不烧钱）
- 派单树 DRILL 真下钻 `/task/{子id}`；AUTO 派活默认关（开启需 confirm，防页面挂机烧钱）
- 状态词对齐后端 `PROCESSING`
- 原版备份：`_preview/workbench_before_20261102.html`

## 部署前校验

- jar 内模板 md5 `1117f5fa7564956ff3757f3f1a5cadfa` 与源文件一致，1443 行
- class 清单比对：**LOST=0 / NEW=0**（239 全同）→ 纯模板改动
- 服务器端包 sha256 与本地一致后才落位

## 部署后验收（全部通过）

| 检查 | 结果 |
|---|---|
| `systemctl is-active lenscabin-merchant` | active（新 pid 2712432） |
| 启动日志 | `Started MerchantApplication in 12.794 seconds`（15:48:07），无 FAILED / BeanCreationException / Port 冲突 |
| 8090 | LISTEN 正常 |
| 无会话 curl | 302（登录跳转，路由活着） |
| 带会话 curl（sjdz） | **`/merchant/ai/workbench` = 200** |
| 页面特征 | rosterGrid/wfPanel/graphSvg 等 24 处新 DOM；含 Agent Ops 文案 → 新版真实渲染 |

## 本次特记

- 部署密钥当天 11:11 被服务端轮换（坑 #178），合规新钥未到；经用户明确批准按「开发阶段正常部署」用现有可登钥执行。规矩 248 门禁的其余项（备份/回滚点/校验）全部保留执行。
- 门禁脚本 `pre-deploy-verify.sh` 同步修复了「SSH 连不上 → 误报 jar 不存在/服务挂了」的缺陷（坑 #179），已随 `b715aae` 入库。
- 遗留：`/roster` 接口未覆盖微信营销/QQ 通道岗（页面如实显示 NO API），后端补 `lc_wx_*` 查询属下一次改动。

## 补记 16:00 · 入口热修（layout.html）

- **问题**：侧边栏「数字员工中心 → AI 数字员工中心」仍指向 `/merchant/ai/pipeline`（layout.html:184），新控制台没有菜单入口，用户点进来看到的还是旧页 → 「没有按你设计的页面执行」。
- **修复**：layout.html 该项改指 `@{/merchant/ai/workbench}`；内容流水线仍可从 AI 各页二级导航到达。
- **方式**：生产 zip 单文件热更新 jar 内 `BOOT-INF/classes/templates/merchant/layout.html`（免重传 98MB），重启后 `Started in 11.99s`（15:59:56）。
- **回滚点**：`mod-merchant.jar.bak-<ts>-pre-layoutfix`（热修前完整 jar）。
- **验收**：生产 Playwright 模拟用户点击「数字员工中心 → AI 数字员工中心」→ 落地 `/merchant/ai/workbench`，控制台首屏完整渲染，0 JS 错误。
