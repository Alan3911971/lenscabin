#!/usr/bin/env bash
# ============================================================================
# Agent 平台（rt / gateway → 数据面 PG）成本基线 · 只读
# 2026-10-30 by workbuddy-agent（LC-AGENT-COST-1029）
#
# 在**生产机**上直接跑：bash agentp_cost_baseline.sh
# 不写任何数据，不改任何配置，只 SELECT。
#
# ★ 这个脚本存在的原因：est/actual 的比值极容易被误读。
#   2026-10-29 的诊断把「38 倍」当成成本事实写进了共享记忆，实际是
#   `verify/e2e_sync.py:one_call(max_tokens=8)` 这类**验证脚本故意压低 max_tokens**
#   来测「多退少补」产生的数据。按 policy 默认 512 反算，真实比值是 0.6~4.1（均值 2.46）。
#
# ★ 判据（本脚本自动分类，不用人肉挑）：
#   生产 policy 的 max_tokens 最小是 256（GEO_PROBE），est = max_tokens + 输入估算，
#   所以**任何 est < 256 的行，一定是调用方把 max_tokens 压到了 policy 以下**
#   → 属测试/异常调用，其 actual/est 比值不能当作成本口径。
#   本脚本把这类行单独计数，比值只在 est >= 256 的行上算。
# ============================================================================
set -uo pipefail

PG_CT=agent-platform-dp-pg-1
PG_DB=agentp
PG_USER=agentp
PW_FILE=/opt/agentp/secrets/pg_pass

if [ ! -r "$PW_FILE" ]; then echo "FATAL: 读不到 $PW_FILE"; exit 1; fi
PW=$(tr -d '\n\r' < "$PW_FILE")
if ! docker ps --format '{{.Names}}' | grep -qx "$PG_CT"; then
    echo "FATAL: 容器 $PG_CT 未运行"; exit 1
fi

q() { docker exec -e PGPASSWORD="$PW" "$PG_CT" psql -U "$PG_USER" -d "$PG_DB" -c "$1" 2>&1; }

echo "============================================================"
echo "Agent 平台成本基线（只读）  $(date '+%F %T')"
echo "============================================================"

echo
echo "【0】按 provider 分组：先分出「真模型」和「mock 兜底」"
q "SELECT provider, model, COUNT(*) calls,
          SUM(est_tokens) est, SUM(actual_tokens) actual,
          ROUND(AVG(actual_tokens)) avg_actual
     FROM dp_quota_ledger WHERE state='SETTLED'
    GROUP BY 1,2 ORDER BY actual DESC NULLS LAST;"

echo
echo "【1】口径分类：est < 256 = 调用方压了 max_tokens（测试/异常），不计入成本比值"
q "SELECT CASE WHEN est_tokens < 256 THEN 'harness(est<256,不可作成本口径)'
              ELSE 'production(est>=256)' END AS klass,
          CASE WHEN provider='mock-local' THEN 'mock' ELSE 'real' END AS kind,
          COUNT(*) calls, SUM(actual_tokens) actual
     FROM dp_quota_ledger WHERE state='SETTLED'
    GROUP BY 1,2 ORDER BY 1,2;"

echo
echo "【2】★ 核心判据：只在 est>=256 且非 mock 的行上算 actual/est"
q "SELECT ROUND(AVG(actual_tokens::numeric/NULLIF(est_tokens,0)),2) ratio_avg,
          ROUND(PERCENTILE_CONT(0.95) WITHIN GROUP
                (ORDER BY actual_tokens::numeric/NULLIF(est_tokens,0))::numeric,2) ratio_p95,
          ROUND(MIN(actual_tokens::numeric/NULLIF(est_tokens,0)),2) ratio_min,
          ROUND(MAX(actual_tokens::numeric/NULLIF(est_tokens,0)),2) ratio_max,
          COUNT(*) n
     FROM dp_quota_ledger
    WHERE state='SETTLED' AND est_tokens >= 256 AND provider <> 'mock-local';"

echo
echo "【3】逐行明细（含口径分类，便于人工复核）"
q "SELECT id, agent_type, source, provider, model, est_tokens est, actual_tokens actual,
          ROUND(actual_tokens::numeric/NULLIF(est_tokens,0),1) ratio,
          CASE WHEN est_tokens < 256 THEN 'HARNESS' ELSE 'prod' END klass,
          created_at
     FROM dp_quota_ledger WHERE state='SETTLED'
    ORDER BY actual_tokens DESC;"

echo
echo "【4】最贵的 run（agent_run_id 为 null 说明调用方没传 run_id，per-run 聚合失效）"
q "SELECT COALESCE(agent_run_id,'(null)') run_id, agent_type, provider, model,
          SUM(est_tokens) est, SUM(actual_tokens) actual, COUNT(*) calls
     FROM dp_quota_ledger WHERE state='SETTLED'
    GROUP BY 1,2,3,4 ORDER BY actual DESC NULLS LAST LIMIT 10;"

echo
echo "【5】失败行（白烧钱）+ 状态分布"
q "SELECT state, COUNT(*) n, SUM(est_tokens) est, SUM(actual_tokens) actual
     FROM dp_quota_ledger GROUP BY 1 ORDER BY n DESC;"
q "SELECT id, agent_type, provider, model, est_tokens, error_code, created_at
     FROM dp_quota_ledger WHERE state='FAILED' ORDER BY id DESC LIMIT 10;"

echo
echo "============================================================"
echo "怎么读结果："
echo "  * 【2】的 ratio_avg > 3 且样本 n >= 20 → 才算坐实「在为推理 token 付费」，"
echo "    此时才值得去做模型分级/关 thinking。n 太小（当前 n=0~6）时任何结论都是噪声。"
echo "  * ratio < 2 → 钱不在 thinking 上，主攻上下文压缩（loop.py 每轮重发全量历史，O(N^2)）。"
echo "  * 【1】里 harness 占比高 → 说明账本里大部分是验证脚本数据，别拿它算成本。"
echo "  * 【4】run_id 大量为 null → per-run 聚合不可用，需先落 run_id（代码改动，待授权）。"
echo "============================================================"
