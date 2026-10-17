## 6 待开发模块拆任务（LC-AI-*，2026-10-16 by codex-d1，基于抓词 GEO 逆向初报 §5）

> ⚠️ 本段为追加建议（按规矩 27：一次授权一次合并），Hermes 拍板后再写入 task_board.lenscabin.json 的 tasks[] 段
> ⚠️ 命名空间：LC-AI-*（不与 workbuddy-agent 的 LC-SCAN-* / LC-GEO-* 冲突）
> ⚠️ 所有状态默认 pending，bot 默认 codex-d1；可派给豆包（doubao）并行

### 6 模块 → 任务表

| 任务ID         | 模块     | 优先级 | 状态    | 描述                                                                                          | bot        | depends_on        |
|--------------|--------|---:|------|---------------------------------------------------------------------------------------------|-----------|------------------|
| LC-AI-MON-001 | 📊 监测  | P1 | pending | 品牌声量趋势图 + 关键词排名表 + AI 内容效果数据（视频/图文/文章 各自曝光/点击/转化）—— 数据源先落 DB，让业务跑通后再接外部监测 API | codex-d1  | -                |
| LC-AI-MON-002 | 📊 监测  | P1 | pending | 卡片式仪表板布局（声量/排名/AI 效果 三卡）+ 时间区间切换（7d / 30d / 90d / 自定义）—— 复用既有 Chart.js 风格 | codex-d1  | LC-AI-MON-001    |
| LC-AI-AUTO-002| ⚙️ 自动化 | P1 | pending | 定时自动生成（cron 扫描 pending 关键词组 → 调 AI 批量生内容）—— 复用 2026-10-15 上线的 PipelinePublishScheduler 模式，加 PG/Cron/Mysql Event 三选一 | codex-d1  | -                |
| LC-AI-CFG-001 | 🔧 配置  | P1 | pending | 品牌初始化（品牌名/简介/产品列表/官网/联系方式）—— 一期只做 CRUD，不接外部品牌库；UI 跟 GEO 对齐 | codex-d1  | -                |
| LC-AI-CFG-002 | 🔧 配置  | P1 | pending | 提示词模板管理（写作规范/内容模板，sp_key + content）—— 复用既有 StoreConfig 模式                    | codex-d1  | LC-AI-CFG-001    |
| LC-AI-CFG-003 | 🔧 配置  | P1 | pending | AI 模型配置（按用途分组：文本生成/图像/视频，每组选 provider+model+api_key 加密存）—— 走火山/智谱/OpenAI 三选一 | codex-d1  | -                |
| LC-AI-MEM-001 | 🏠 成员  | P2 | pending | 成员列表 + 邀请 + 角色权限矩阵（owner/editor/viewer）—— 跟 merchant 表外挂，不动 lc_user                    | codex-d1  | -                |
| LC-AI-DIST-001| ✈️ 分发  | P0 | pending | 多平台分发 adapter 框架（公众号/小红书/抖音/知乎/视频号/微博/B站）—— 一期只做 2 个（公众号 + 抖音），余下 stub | codex-d1  | LC-AI-CFG-003    |
| LC-AI-DIST-002| ✈️ 分发  | P0 | pending | 分发记录表 lc_distribute_log + 重试队列 + 失败回执到内容详情按钮红 badge                                              | codex-d1  | LC-AI-DIST-001   |
| LC-AI-PUSH-001| 📢 投放  | P2 | pending | 投放计划 + 渠道 + 预算消耗报表（不接真投放 API，纯内部记账 + 预留 OAuth 接入位）                                              | codex-d1  | -                |

### 关键依赖图

```
LC-AI-CFG-001 ─┬─→ LC-AI-CFG-002
               └─→ LC-AI-CFG-003 ─┬─→ LC-AI-AUTO-002
                                    └─→ LC-AI-DIST-001 ─→ LC-AI-DIST-002

LC-AI-MON-001 ─→ LC-AI-MON-002
LC-AI-MEM-001 (独立)
LC-AI-PUSH-001 (独立)
```

### 拍板 4 件事（建议同时上报 Hermes）

1. **逆向我用 C 方案（静态扒）拿到栈确证；要登录态完整 DOM 必须起 CDP（Edge 92xx 端口）** —— 是否现在拨 Edge？
2. **6 模块里程碑排期** —— 建议第一波先做 LC-AI-CFG-001 / LC-AI-DIST-001 / LC-AI-MON-001（P1+P0），其余下个迭代
3. **doubao 接活范围** —— 豆包能接纯前端 CSS/JS（HTML 模板、UI 调样式）+ 简单 Service；但 tRPC / Better Auth 集成让 codex-d1 主刀
4. **AI 模型默认走火山引擎** —— 与既有 AI 试戴通道对齐；图像用"即梦/豆包"备选

---

*该 addenda 由 codex-d1 草拟，未写入 task_board.lenscabin.json 的 tasks[]，待 Hermes 拍板。*