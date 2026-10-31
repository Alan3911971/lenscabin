# 发版记录 2026-10-31：数字员工面板去假 + 卡死任务自动收敛

- 变更类型：java（含模板）
- 模块：`mod-merchant`（+ `mod-ai-agent` 判定器单测）
- 部署时间：2026-10-31 23:27（第一版）、23:47（第二版，修状态灯被覆盖）
- 生产 jar：`07cf35aacd6840a0e2d686f80fdfd787a5460a3f6fd9cd8a41bc5dc5194cea02`
- 回滚点：`/opt/lenscabin/backup/mod-merchant.jar.bak-20261031-232708`、`…bak-20261031-235227`
- **窗口外发版审批**：用户于 2026-10-31 晚间提出「Agent 还没有处理完」，要求当场解决；
  批准人 = 用户本人（会话内授权），`APPROVED=1` 越窗执行（规矩 §10.3）。

---

## 一、用户诉求

> https://sj.lenscabin.com/merchant/ai/pipeline?tab=workbench 这个里面的 Agent 还没有处理完

「数字员工」面板（`pipeline.html` 的 workbench 标签页）画了 10 张 Agent 卡片。

## 二、先查清楚「没处理完」到底指什么

用生产内 Playwright 带会话打开页面逐个抓卡片文本，再对每张卡回查它自己的产出表：

| 卡片 | 面板原来写的 | 真实情况 |
|---|---|---|
| 内容创作 | ● 运作中 | 真有数据，但 2 条卡在「生成中」 |
| 微信 / QQ | ● 0 在线 / ● 1 在线 | 真实 |
| **营销推广** | **● 已上线** | **一个数字都没有；`lc_agent_task` 里 2 条 FAILED 完全隐形** |
| **GEO** | **● 运作中 / GEO 模块已启用** | **真有 9 批巡检 / 22 结果 / 26 信源，但一个都没显示** |
| 智能运营官 | **没有卡片** | 真跑过 2 次，成功 2 |
| 会员关怀 | **没有卡片** | 真跑过 1 次，成功 1 |
| 开单 / 进销存 / 客服 / 数据 | 规划中 | 代码里没有任何一行产出 |
| 技术 | 二期 | 同上 |

**10 张卡里 7 张是假的**，而且真在干活的（运营官、会员关怀）反而不在册。

另外挖出两个实体问题：

1. **卡死**：id=22 的 `video_status=GENERATING` 从 2026-10-22 09:41 起没变过，
   卡了 **13788 分钟（9.6 天）**，页面只写「生成视频中…」。id=12 同类。
2. **口径**：统计第一格标「本周已发布」，代码数的却是 `status=COMPLETED`
   （内容写完了 ≠ 真发出去了），而且它是全量累计，根本没有时间窗口。

## 三、根因

### 3.1 卡死的根因：状态机只有一个推进者 —— 浏览器

`ContentPipelineService.pollVideoStatus()` 只有前端定时器会调用。用户关掉页面，
就再也没人去问视频服务的结果，流水线永远停在 `VIDEO_GENERATING`。
**把状态机的推进权交给浏览器，而浏览器是最不可靠的那个。**

顺带查出：生产视频服务的 **API Key 已失效**（直连返回 `HTTP 401 Invalid credentials`），
而 `isConfigured()` 只判 key 非空、不判有效性，所以提交时以为配好了 —— 这两条任务的
视频其实不可能生成出来。

### 3.2 面板说假话的根因：状态不是从产出表算出来的

状态写死在 HTML 里，没有任何机制要求它和真实产出对得上。
「规划中」这个措辞尤其有害 —— 它暗示有排期、在推进，而事实是「没做」。

## 四、改了什么

**后端**

- `GET /merchant/api/ai/employee/roster`（新，MerchantDigitalEmployeeController）
  唯一口径：**`realized` 由「这张卡能不能查到它自己的产出表」决定**。
  CONTENT ← `lc_ai_content_pipeline`；MARKETING / OPERATIONS / CONCIERGE ← `lc_agent_task`；
  GEO ← `lc_geo_inspect_run` / `_result` / `_competitor` / `_source`；
  查不到的一律 `realized=false`。同时吐出 `stuck`（卡住多久 + 卡在哪一步）与 `failures`（含原因）。
  **查询出错时显示「○ 状态未知」，绝不退回写死的「运作中」。**
- `PipelineAutoHealService.reapOrphanVideos()`（新，`@Scheduled` 300s）
  扫 `VIDEO_GENERATING + GENERATING` 且闲置 > 10 分钟的：
  < 120 分钟后台代问一次 `pollVideoStatus()`；≥ 120 分钟判定孤儿化，
  `video_status='FAILED', status='COMPLETED', final_content=step5_output`。
  一轮最多 3 条；调度自身绝不抛异常（否则 @Scheduled 线程死掉，以后再也不调度）。

**前端（增量，未重写页面）**

- 10 张卡 + 新增 2 张（智能运营官 / 会员关怀），状态灯与统计全部由 roster 驱动；
- 未实现的压暗并直说「这个功能还没做。面板以前把它写成『规划中』…」；
- 卡住的任务在内容卡内置顶显示「已卡 N 天 + 卡在哪一步」；
- 统计格改数 `PUBLISHED`，标签改「累计真实发布」；
- `contentFootStatus()`：修「roster 设的红灯被 loadRealtime 后一步覆盖成『● 运作中』」——
  同一块 DOM 两个写者，正确性取决于网络返回顺序，是偶发 bug 的温床。

## 五、生产实测

| 指标 | 改前 | 改后 |
|---|---|---|
| 面板假卡 | 7 / 10 | **0 / 12** |
| 卡住任务 | id=22 卡 9.6 天、id=12 卡数月，`VIDEO_GENERATING` = 2 | **0**（启动 2 分钟内自动收敛） |
| 隐形失败 | MARKETING 2 次 FAILED 无处可见 | 卡片红灯 + 原始报错可见 |
| 名册统计 | — | realized 5 / pending 5 / failed 2 / stuck 0 |
| 服务 | — | active，`NRestarts=0` |

兜底日志实证：`[video-reap] 流水线[CP949EEA4A] 视频生成闲置 13788 分钟无结果，判失败并退回已完成`。

**新增 ERROR：0**。日志内 4 条 ERROR 的归属均已核对：
08:06 OmniRoute 504（历史）；23:29 视频查询 401（正是本次要暴露的事实，Key 失效）；
23:29 / 23:52 两条 `AsyncRequestNotUsableException: Broken pipe` = 探测工具自己提前断连，非业务错误。

### 5.1 造数验证（补记 23:58）

上面表里「卡住 0」是收敛后的结果，但**「卡住时看得见」这件事必须单独验证**：
否则只能证明兜底会清掉它，不能证明人曾经看见过它。

做法：临时把 id=8 改成 `VIDEO_GENERATING + GENERATING + updated_at = 3 天前`，然后立刻查 roster。

- 接口：`stuckCount=1`、`CONTENT tone=red`、`statusText=● 有卡住的任务`、
  `STUCK id=8 已卡 3 天 :: 视频正在生成，长时间未回写结果`
- 页面（Playwright 带会话）：内容创作卡置顶显示
  `⏱ 新款防蓝光眼镜… 已卡 3 天 | 视频正在生成，长时间未回写结果 | 待处理`，
  状态灯为红色 `● 有卡住的任务` —— **修复前这里会被覆盖成「● 运作中」，修复后正确**。
- 随后被兜底自动处理掉：`[video-reap] 流水线[CPB72B567B] 视频生成闲置 4320 分钟未返回结果，
  已判定失败`，`VIDEO_GENERATING` 归零。
- 测试数据已还原（id=8 恢复 `COMPLETED / SUCCESS / 原 updated_at`），全量复核无残留。

## 六、单测

`PipelineCompletenessTest` 15/15、`PipelineAutoHealServiceTest` 11/11、
放行闸回归 `Release*Test + VideoProbe + Mp4Duration` 47/47。

## 七、没做完 / 已知问题（不装作验过）

1. **视频服务 API Key 失效**（401）。本批没改：修它属于配置变更，要单独走窗口。
   在它修好之前，任何「重跑视频」都会失败 —— 但脚本残缺已经能自愈了。
2. `AiAgentServiceTest.call_withUnknownAgent_shouldReturnDefaultMessage`
   全量 `mvn test` 时红灯。已用 `git stash` 撤掉本次改动对照跑过，**与本批无关**，
   属既有技术债，未顺手改，登记待办。
3. `final_content` 存在历史残缺：id=12 / id=18 都是 `step5_output` 有值而 `final_content` 为 NULL。
   经核对**不是本次造成**（id=18 未被本次触碰，同样是 NULL）。属既有数据问题，登记待办。
4. 跨门店越权未实测（生产只有 `store_id=1`，造不出来）。

## 八、记账

坑 **#155**（状态机推进者必须在服务端）、**#156**（面板状态必须能被查询证伪）、
**#157**（统计标题与取数同源）、**#158**（同一 DOM 两个写者）；
规矩 **264 / 265**；知识图谱 **#51**。
