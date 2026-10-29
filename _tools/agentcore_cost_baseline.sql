-- ============================================================
-- 数字员工（agentcore/ModelRouter）成本基线 SQL · 只读
-- 2026-10-30 由智能体成本诊断（LC-AGENT-COST-1029）产出
--
-- 口径说明（先读再跑）：
--  * lc_quota_consumption 的列名已对照 ModelRouterService 写入代码核实：
--    store_id / quota_type('MODEL') / agent_type / model_tokens / source('AGENT')
--    / remark / created_at。
--  * model_tokens = 上游真实 usage（prompt+completion+reasoning，见
--    ModelRouterService 计费注释）。**est 未落库** → 「actual/est 比值」
--    在 MySQL 侧算不出来；该判据要走数据面 PG 的 dp_quota_ledger
--    （SQL 见 共享记忆《智能体成本控制诊断》）。
--  * **流水表没有 run_id 列** → per-run 聚合目前做不到；要先落 run_id
--    （代码改动，待授权）。本脚本先用「按天 × agent_type」口径拿基线。
--  * 执行前先 SHOW COLUMNS 复核（GEO 坑教训：写 SQL 前先看真实列）。
--  * MySQL 5.7：无窗口函数、无 PERCENTILE_CONT，用分桶近似。
--
-- 用法：
--   PW=$(ssh -p 5366 root@121.229.160.2 "cat /root/mysql_pw_20261022.txt")
--   mysql -ulenscabin_com -p"$PW" lenscabin_com < 本文件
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
--    若 >=50k 桶占比高 → 坐实推理模型 thinking token 是大头（38 倍效应）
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

-- ④ 调用成败与失败足迹（近 14 天，ai_call_log）
--    列名对照 AiCallLog 写入代码：site_id / model_name / call_type / cost /
--    status / created_at。FAILED 行的 cost 是白烧的调用成本。
SELECT DATE(created_at) AS d, call_type, status,
       COUNT(*) AS c, ROUND(SUM(cost)) AS tokens
  FROM ai_call_log
 WHERE created_at >= DATE_SUB(CURDATE(), INTERVAL 14 DAY)
   AND call_type LIKE 'chat_%'
 GROUP BY 1, 2, 3
 ORDER BY 1 DESC, 5 DESC;

-- ⑤ 门店余额 vs 消耗对账（近 30 天）
--    ★ 执行前先 SHOW COLUMNS FROM lc_store_quota_model;（列名以生产为准，
--      历史坑：tryon_count NOT NULL 无默认 / agent_type 下划线命名）
--    若与 ①② 合计对不上，优先怀疑时区/双 host 账号（坑 2026-10-22-14）。
SELECT q.store_id, q.balance, q.total_consumed,
       (SELECT IFNULL(SUM(c.model_tokens), 0)
          FROM lc_quota_consumption c
         WHERE c.store_id = q.store_id
           AND c.quota_type = 'MODEL' AND c.source = 'AGENT'
           AND c.created_at >= DATE_SUB(NOW(), INTERVAL 30 DAY)) AS tokens_30d
  FROM lc_store_quota_model q;

-- ============================================================
-- 跑完之后怎么判：
--  * ② 的 top10/total > 0.6  → 费用高度集中，先做门店级日 token 上限（双限）。
--  * ③ 的 e.>=50k 桶 calls 占比 > 20% → thinking token 是大头，
--    主攻模型分级/关 thinking；否则主攻上下文压缩。
--  * ④ 的 FAILED 行多 → 先修失败重试路径，别急着降本。
-- ============================================================
