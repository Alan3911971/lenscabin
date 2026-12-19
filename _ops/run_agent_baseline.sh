#!/bin/bash
# 数字员工（agentcore/ModelRouter）成本基线 · 只读
# 用法：在本机 ssh 调用后只看输出；口令只在服务器内部使用，不外传。
#   ssh ... root@121.229.160.2 "bash /root/run_agent_baseline.sh"
set -u
# ★ 口令文件不写死：轮换后文件名会变（2026-10-22 那份已被清理），
#   写死路径会静默变成空密码 → 连续 Access denied，看起来像"密码错了"。
#   这里按候选路径探测，找不到就立刻退出，不做无意义的认证尝试。
PW=""
for f in /root/mysql_pw*.txt /root/.mysql_pw /root/db_pw*.txt /root/.my.cnf; do
    [ -r "$f" ] || continue
    if [ "$f" = "/root/.my.cnf" ]; then PW="__MYCNF__"; else PW=$(cat "$f"); fi
    PWFILE="$f"; break
done
if [ -z "$PW" ]; then
    echo "!! 找不到 MySQL 口令文件（已探测 /root/mysql_pw*.txt、/root/.mysql_pw、/root/db_pw*.txt、/root/.my.cnf）"
    echo "!! 请先确认口令存放位置，或用宝塔面板「数据库」页的 phpMyAdmin 直接跑 _tools/agentcore_cost_baseline.sql"
    exit 2
fi
if [ "$PW" = "__MYCNF__" ]; then
    MY="mysql --force lenscabin_com"
else
    MY="mysql --force -ulenscabin_com -p$PW lenscabin_com"
fi

echo "===== ① SHOW COLUMNS（先核实真实列名，坑教训）====="
$MY -e "SHOW COLUMNS FROM lc_quota_consumption;" 2>&1
echo "----- ai_call_log 表是否存在 -----"
$MY -e "SHOW TABLES LIKE '%call_log%';" 2>&1
echo "----- lc_store_quota_model -----"
$MY -e "SHOW COLUMNS FROM lc_store_quota_model;" 2>&1

echo
echo "===== ② 各 agent_type 每日 token（近 14 天）====="
$MY -e "SELECT DATE(created_at) AS d, agent_type, COUNT(*) AS calls, SUM(model_tokens) AS tokens, ROUND(AVG(model_tokens)) AS avg_per_call FROM lc_quota_consumption WHERE quota_type='MODEL' AND source='AGENT' AND created_at >= DATE_SUB(CURDATE(), INTERVAL 14 DAY) GROUP BY 1,2 ORDER BY 1 DESC, 4 DESC;" 2>&1

echo
echo "===== ③ 单次调用 token 分桶（近 30 天）====="
$MY -e "SELECT CASE WHEN model_tokens<1000 THEN 'a.<1k' WHEN model_tokens<5000 THEN 'b.1k-5k' WHEN model_tokens<20000 THEN 'c.5k-20k' WHEN model_tokens<50000 THEN 'd.20k-50k' ELSE 'e.>=50k' END AS bucket, COUNT(*) AS calls, SUM(model_tokens) AS tokens FROM lc_quota_consumption WHERE quota_type='MODEL' AND source='AGENT' AND created_at >= DATE_SUB(CURDATE(), INTERVAL 30 DAY) GROUP BY 1 ORDER BY 1;" 2>&1

echo
echo "===== ④ 门店集中度（近 30 天 TOP10 / 总量）====="
$MY -e "SELECT (SELECT SUM(t) FROM (SELECT SUM(model_tokens) AS t FROM lc_quota_consumption WHERE quota_type='MODEL' AND source='AGENT' AND created_at >= DATE_SUB(CURDATE(), INTERVAL 30 DAY) GROUP BY store_id ORDER BY t DESC LIMIT 10) x) AS top10_tokens, (SELECT SUM(model_tokens) FROM lc_quota_consumption WHERE quota_type='MODEL' AND source='AGENT' AND created_at >= DATE_SUB(CURDATE(), INTERVAL 30 DAY)) AS total_tokens;" 2>&1

echo
echo "===== ⑤ 调用成败（近 14 天，ai_call_log）====="
$MY -e "SELECT DATE(created_at) AS d, call_type, status, COUNT(*) AS c, ROUND(SUM(cost)) AS tokens FROM ai_call_log WHERE created_at >= DATE_SUB(CURDATE(), INTERVAL 14 DAY) AND call_type LIKE 'chat_%' GROUP BY 1,2,3 ORDER BY 1 DESC, 5 DESC;" 2>&1

echo
echo "===== ⑥ 全量 agent_type 汇总（近 30 天，看数字员工占比）====="
$MY -e "SELECT agent_type, source, COUNT(*) AS calls, SUM(model_tokens) AS tokens, MIN(created_at) AS first_at, MAX(created_at) AS last_at FROM lc_quota_consumption WHERE created_at >= DATE_SUB(CURDATE(), INTERVAL 30 DAY) GROUP BY 1,2 ORDER BY 4 DESC;" 2>&1
