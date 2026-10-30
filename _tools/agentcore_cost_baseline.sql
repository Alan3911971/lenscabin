-- ============================================================
-- 数字员工 / Agent 平台成本基线 SQL · 只读
-- 2026-10-30 由智能体成本诊断（LC-AGENT-COST-1029）产出，同日修正为可跑通版本
--
-- ★★ 先读这条，否则一定会得出错误结论 ★★
--   **`dp_quota_ledger` 里的 actual/est 比值，在 2026-10-28 那批数据上是测试噪声，不是成本。**
--   原因：验证脚本 `verify/e2e_sync.py:one_call(max_tokens=8)` 与
--   `gateway/verify/e2e_upstream.py` 的 U2.14 用例**故意把 max_tokens 压到 8/32**，
--   为的是验证「多退少补」路径。而 est = max_tokens + 输入估算，于是 est≈35、actual≈2130，
--   算出 60 倍。按生产 policy 默认 max_tokens=512 反算，真实比值是 **0.6~4.1（均值 2.46）**。
--   → 引用这个比值时必须同时说明 max_tokens 口径，否则「38 倍」会把人带去做错的投资。
--
-- 口径说明：
--  * 两条链路要分开算，混在一起没有意义：
--      ① 数字员工（agentcore / ModelRouter）→ MySQL `lc_quota_consumption`，source='AGENT'
--      ② Agent 平台 rt（gateway→dp）→ 数据面 PG `dp_quota_ledger`（见 _tools/agentp_cost_baseline.sh）
--    本文件只覆盖 ①。**①的 model_tokens 是上游真实 usage，est 不落库**，
--    所以「actual/est 比值」在 MySQL 侧算不出来，必须去 PG 侧（用上面那个 .sh）。
--  * **流水表没有 run_id 列** → per-run 聚合做不到；要落 run_id 属于代码改动（待授权）。
--  * 执行前先 SHOW COLUMNS 复核（GEO 坑教训：写 SQL 前先看真实列）。
--    ⚠️ 2026-10-30 实测：`lc_store_quota_model` 只有
--      (id, balance, store_id, total_consumed, total_recharged, updated_at)，**没有 quota_type**。
--  * MySQL 5.7：无窗口函数、无 PERCENTILE_CONT，用分桶近似。
--
-- 用法：
--   PW=$(ssh -p 8036 -i ~/.ssh/tycloud-deploy.key root@121.229.160.2 "cat /root/mysql_pw_20261022.txt")
--   # 生产机上有 /root/.my.cnf（600），直接： mysql lenscabin_com < 本文件
-- ============================================================

-- ① 各 agent_type 每日 token 消耗与单均（近 14 天）——看钱花在哪个角色上
SELECT DATE(created_at) AS d, agent_type,
       COUNT(*) AS calls,
       SUM(model_tokens) AS tokens,
       ROUND(AVG(model_tokens)) AS avg_per_call
  FROM lc_quota_consumption
 WHERE quota_type = 'MODEL' AND source = 'AGENT'
   AND created_at >= DATE_SUB(CURDATE(), INTERVAL 14 DAY)
 GROUP BY 1, 2
 ORDER BY 1 DESC, 4 DESC;

-- ② 门店集中度（近 30 天）：TOP10 门店 token 占总量比例
--    ——「少数门店吃掉大头」是定价与限流的第一依据
SELECT
  (SELECT SUM(t) FROM (
     SELECT SUM(model_tokens) AS t FROM lc_quota_consumption
      WHERE quota_type='MODEL' AND source='AGENT'
        AND created_at >= DATE_SUB(CURDATE(), INTERVAL 30 DAY)
      GROUP BY store_id ORDER BY t DESC LIMIT 10) x) AS top10_tokens,
  (SELECT SUM(model_tokens) FROM lc_quota_consumption
    WHERE quota_type='MODEL' AND source='AGENT'
      AND created_at >= DATE_SUB(CURDATE(), INTERVAL 30 DAY)) AS total_tokens;

-- ③ 单次调用 token 分桶（近 30 天）——P50/P95 的免窗口函数近似
--    2026-10-30 实测：近 30 天全部落在 a.<1k（49 次/32484）与 b.1k-5k（3 次/3587），
--    **没有一条 ≥20k** → 说明「一次聊天几块钱」不是数字员工这条链路造成的。
SELECT CASE WHEN model_tokens < 1000  THEN 'a.<1k'
            WHEN model_tokens < 5000  THEN 'b.1k-5k'
            WHEN model_tokens < 20000 THEN 'c.5k-20k'
            WHEN model_tokens < 50000 THEN 'd.20k-50k'
            ELSE 'e.>=50k' END AS bucket,
       COUNT(*) AS calls,
       SUM(model_tokens) AS tokens
  FROM lc_quota_consumption
 WHERE quota_type='MODEL' AND source='AGENT'
   AND created_at >= DATE_SUB(CURDATE(), INTERVAL 30 DAY)
 GROUP BY 1 ORDER BY 1;

-- ④ 调用成败与失败足迹（近 14 天）
--    ⚠️ 表名是 `lc_ai_call_log`（不是 ai_call_log）。
--    列名对照 AiCallLog 写入代码：site_id / model_name / call_type / cost / status / created_at。
--    FAILED 行的 cost 是白烧的调用成本。
--    注意：**Agent 平台 rt 链路的调用不写这张表**（只写 dp_quota_ledger），
--    所以这里看不到 ark/doubao 的记录，别据此判断「没调用过」。
SELECT DATE(created_at) AS d, call_type, status,
       COUNT(*) AS c, ROUND(SUM(cost)) AS tokens
  FROM lc_ai_call_log
 WHERE created_at >= DATE_SUB(CURDATE(), INTERVAL 14 DAY)
   AND call_type LIKE 'chat_%'
 GROUP BY 1, 2, 3
 ORDER BY 1 DESC, 5 DESC;

-- ⑤ 门店余额 vs 消耗对账（近 30 天）
--    ★ `lc_store_quota_model` 无 quota_type 列（2026-10-30 实测），去掉该维度。
--    若与 ①② 合计对不上，优先怀疑时区/双 host 账号（坑 2026-10-22-14）。
SELECT q.store_id, q.balance, q.total_recharged, q.total_consumed,
       (SELECT IFNULL(SUM(c.model_tokens), 0)
          FROM lc_quota_consumption c
         WHERE c.store_id = q.store_id
           AND c.quota_type = 'MODEL' AND c.source = 'AGENT'
           AND c.created_at >= DATE_SUB(NOW(), INTERVAL 30 DAY)) AS tokens_30d
  FROM lc_store_quota_model q;

-- ⑥ 账本闭合（新增，2026-10-30）：balance + total_consumed 必须等于 total_recharged
--    ⚠️ 必须排除 agent_type='SYSTEM_RECHARGE' 的充值流水行，
--       否则会把「充值」当成「消耗」，差额正好等于充值额（100 万）。
SELECT q.store_id, q.balance, q.total_consumed, q.total_recharged,
       q.balance + q.total_consumed AS bal_plus_cons,
       IF(q.balance + q.total_consumed = q.total_recharged, 'PASS', 'FAIL') AS verdict
  FROM lc_store_quota_model q;

-- ============================================================
-- 跑完之后怎么判（2026-10-30 用实数据校准过阈值）：
--  * ② 的 top10/total > 0.6  → 费用高度集中，先做门店级日 token 上限（双限）。
--  * ③ 没有 >=20k 的桶 → 「又慢又贵」不在数字员工链路，去查 Agent 平台 rt（PG 侧）。
--  * ④ 的 FAILED 行多 → 先修失败重试路径，别急着降本。
--  * ⑥ 出现 FAIL → 先修账务，任何成本优化都建立在账对不对之上。
-- ============================================================
