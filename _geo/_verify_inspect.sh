#!/bin/bash
# GEO 部署后端到端验证（2026-10-13）：建验证项目 -> 录 3 条问句 -> 真跑巡检 -> 核对落库与扣费
set -e
M="mysql -ulenscabin_com -p${DB_PASSWORD:CHANGE_ME_SEE_SERVER} lenscabin_com"
C='GEO202610VERIFY1'

echo "=== 0. 清掉同名历史验证数据 ==="
$M -e "DELETE FROM lc_geo_inspect_result WHERE project_id IN (SELECT id FROM (SELECT id FROM lc_geo_project WHERE project_code='$C') t);" 2>/dev/null || true
$M -e "DELETE FROM lc_geo_inspect_run WHERE project_id IN (SELECT id FROM (SELECT id FROM lc_geo_project WHERE project_code='$C') t);" 2>/dev/null || true
$M -e "DELETE FROM lc_geo_question WHERE project_id IN (SELECT id FROM (SELECT id FROM lc_geo_project WHERE project_code='$C') t);" 2>/dev/null || true
$M -e "DELETE FROM lc_geo_project WHERE project_code='$C';" 2>/dev/null || true

echo "=== 1. 建验证项目 ==="
$M -e "INSERT INTO lc_geo_project (project_code, store_id, brand_name, brand_alias, industry, service_area, package_type, status) VALUES ('$C',1,'试镜仓','[\"试镜仓体验店\",\"试镜仓眼镜\"]','眼镜零售','南京河西','B','RUNNING');"
PID=$($M -N -e "SELECT id FROM lc_geo_project WHERE project_code='$C'")
echo "PID=$PID"

echo "=== 2. 录 3 条问句 ==="
$M -e "INSERT INTO lc_geo_question (project_id, question, category, heat_score, priority, source_channel) VALUES
($PID,'河西这边配眼镜哪家比较专业','SELECTION',80,'P0','部署验证'),
($PID,'南京河西哪里配眼镜靠谱','LOCAL',70,'P1','部署验证'),
($PID,'配眼镜怎么避免被坑','TRUST',65,'P1','部署验证');"
$M -e "SELECT id, question, category, heat_score FROM lc_geo_question WHERE project_id=$PID;"

echo "=== 3. 扣费前余额 ==="
$M -e "SELECT store_id, total_recharged, total_consumed, balance FROM lc_store_quota_model WHERE store_id=1;"

echo "=== 4. 真跑巡检（3 条，串行 3 秒间隔）==="
cd /opt/lenscabin-ai-publisher
python3 geo_probe.py --project-id "$PID" --models minimax --limit 3 --interval 3

echo "=== 5. 落库核对：批次 ==="
$M -e "SELECT id, project_id, round_no, model_list, question_count, model_tokens, status, quota_consumption_id, started_at, finished_at FROM lc_geo_inspect_run WHERE project_id=$PID;"

echo "=== 6. 落库核对：明细 ==="
$M -e "SELECT id, model, question, mentioned, recommended FROM lc_geo_inspect_result WHERE project_id=$PID;"

echo "=== 7. 扣费流水（带 geo_project_id）==="
$M -e "SELECT id, store_id, agent_type, source, model_tokens, geo_project_id, created_at FROM lc_quota_consumption WHERE geo_project_id=$PID;"

echo "=== 8. 扣费后余额 ==="
$M -e "SELECT store_id, total_recharged, total_consumed, balance, (total_recharged-total_consumed) AS should_be, (balance-(total_recharged-total_consumed)) AS diff FROM lc_store_quota_model WHERE store_id=1;"

echo "=== 9. 总览接口口径核对（手工复算提及率）==="
$M -e "SELECT COUNT(*) AS samples, SUM(mentioned) AS mentioned_cnt, SUM(recommended) AS rec_cnt FROM lc_geo_inspect_result WHERE project_id=$PID;"

echo "VERIFY_DONE PID=$PID"
