#!/bin/bash
# T2 上线验证（在生产本机执行，只跑一次）
CK=/tmp/ck.txt
B=http://127.0.0.1:8090
API=$B/merchant/api/ai/release

echo "=== ① 校验：拿 video 的 id 冒充 content ==="
curl -s -b $CK -X POST -d "kind=content&itemId=video:1&decision=RELEASE&score=10&grade=YELLOW" $API/decide; echo

echo "=== ② 校验：驳回不写理由 ==="
curl -s -b $CK -X POST -d "kind=content&itemId=content:1&decision=REJECT" $API/decide; echo

echo "=== ③ 校验：发货放行只勾 2 项 ==="
curl -s -b $CK -X POST -d "kind=shipment&itemId=shipment:1&decision=RELEASE&score=80&grade=RED&checkedFields=商品,规格" $API/decide; echo

echo "=== ④ 取人队列第一条（真实条目） ==="
read ID KIND SC GR < <(python3 - <<'PY'
import json
j = json.load(open('/tmp/q.json'))
r = j['humanQueue'][0]
print(r['id'], r['kind'], r['score'], r['grade'])
PY
)
echo "条目=$ID 产线=$KIND 分数=$SC 等级=$GR"

echo "=== ⑤ 放行这一条（seed=selftest 便于清理） ==="
curl -s -b $CK -X POST -d "kind=$KIND&itemId=$ID&decision=RELEASE&score=$SC&grade=$GR&seed=selftest&checkedFields=商品,规格,数量,收件人" $API/decide; echo

echo "=== ⑥ 再放行同一条（唯一索引必须拦住） ==="
curl -s -b $CK -X POST -d "kind=$KIND&itemId=$ID&decision=RELEASE&score=$SC&grade=$GR&seed=selftest" $API/decide; echo

echo "=== ⑦ 落库证据 ==="
mysql --defaults-file=/root/.my.cnf lenscabin_com -e "SELECT id,item_kind,item_id,decision,reviewer,LEFT(reason,20) reason,checked_fields,batch_seed,score,grade,released_key,created_at FROM lc_release_decision ORDER BY id;"

echo "=== ⑧ 队列是否摘除了这一条 ==="
curl -s -b $CK "$API/queue" -o /tmp/q2.json
python3 - <<PY
import json
j2 = json.load(open('/tmp/q2.json'))
j1 = json.load(open('/tmp/q.json'))
print('放行前 total=%s human=%s' % (j1['total'], j1['humanQueueSize']))
print('放行后 total=%s human=%s released=%s' % (j2['total'], j2['humanQueueSize'], j2['released']))
hit = [r for r in j2['humanQueue'] if r['id'] == '$ID']
print('该条是否还在人队列:', '在（不合格）' if hit else '已摘除')
PY

echo "=== ⑨ 清理自测签字 ==="
mysql --defaults-file=/root/.my.cnf lenscabin_com -e "DELETE FROM lc_release_decision WHERE batch_seed='selftest'; SELECT COUNT(*) AS remain FROM lc_release_decision;"

echo "=== ⑩ 清理后队列回到原状 ==="
curl -s -b $CK "$API/queue" -o /tmp/q3.json
python3 - <<'PY'
import json
j1 = json.load(open('/tmp/q.json'))
j3 = json.load(open('/tmp/q3.json'))
print('原始 total=%s / 清理后 total=%s' % (j1['total'], j3['total']))
print('一致' if j1['total'] == j3['total'] and j1['humanQueueSize'] == j3['humanQueueSize'] else '不一致')
PY
