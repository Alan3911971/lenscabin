#!/usr/bin/env bash
# 验证「批量放行绿色」与「驳回摘队」两条新动作（生产实测，验完清理自测签字）
set -u
CK=/tmp/ck2.txt
API=http://127.0.0.1:8090/merchant/api/ai/release
M="mysql --defaults-file=/root/.my.cnf lenscabin_com"

echo "===== ① 批量放行前：台账行数 ====="
$M -N -e "SELECT COUNT(*) FROM lc_release_decision;"

echo "===== ② 调用 /release-green（期望放行 6 条绿色） ====="
curl -s -b $CK -X POST "$API/release-green" ; echo

echo "===== ③ 台账回读（应为 6 条 shipment，reason 带批量字样） ====="
$M -e "SELECT id,item_kind,item_id,decision,reviewer,LEFT(reason,24) reason,LEFT(checked_fields,10) cf,score,grade,batch_seed FROM lc_release_decision ORDER BY id;"

echo "===== ④ 队列应摘除这 6 条（total 21→15，human 15→9） ====="
curl -s -b $CK "$API/queue" -o /tmp/q6.json
python3 -c "
import json;j=json.load(open('/tmp/q6.json'))
print('total=',j['total'],'human=',j['humanQueueSize'],'released=',j['released'],'rejected=',j['rejected'],'greenAuto=',j['greenAuto'])
"

echo "===== ⑤ 重复批量放行：应一条都放不了（唯一索引拦） ====="
curl -s -b $CK -X POST "$API/release-green" ; echo

echo "===== ⑥ 驳回一条残缺产物 content:12（step3 仅 5 字） ====="
curl -s -b $CK -X POST -d "kind=content&itemId=content:12&decision=REJECT&reason=正文只有5字属残缺产物，请重跑第3步&seed=selftest" "$API/decide"; echo

echo "===== ⑦ 队列：内容应再少 1 条，rejected.content=1 ====="
curl -s -b $CK "$API/queue" -o /tmp/q7.json
python3 -c "
import json;j=json.load(open('/tmp/q7.json'))
print('total=',j['total'],'human=',j['humanQueueSize'],'scope.content=',j['scope'].get('content'),'rejected=',j['rejected'])
ids=[r['id'] for r in j['rows']]
print('content:12 还在队列里吗 ->', 'content:12' in ids)
"

echo "===== ⑧ 清理自测签字（批量 6 条 + 驳回 1 条） ====="
$M -e "DELETE FROM lc_release_decision WHERE reason LIKE '批量放行绿色%' OR batch_seed='selftest';"
$M -e "SELECT COUNT(*) remain FROM lc_release_decision;"

echo "===== ⑨ 清理后队列应回到 21 ====="
curl -s -b $CK "$API/queue" -o /tmp/q8.json
python3 -c "
import json;j=json.load(open('/tmp/q8.json'))
print('total=',j['total'],'human=',j['humanQueueSize'],'greenAuto=',j['greenAuto'],'auto=',j['automationRate'])
"
