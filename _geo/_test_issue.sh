#!/bin/bash
# GEO 工单闭环 + 可见范围修复 —— 部署后验证
B=http://127.0.0.1:8090
J=/tmp/geo_cj_issue.txt
rm -f $J
curl -s -c $J -o /dev/null -X POST -d "username=admin&password=admin123" "$B/merchant/login"

echo "===== 1. 项目可见性（改绑 store_id=2 后应能看到）====="
curl -s -b $J "$B/merchant/api/geo/projects" -o /tmp/pj.json
python3 - <<'PY'
import json
d=json.load(open('/tmp/pj.json',encoding='utf-8'))
print('success=',d.get('success'),'数量=',len(d.get('list',[])))
for x in d.get('list',[]):
    print('  id=%s 品牌=%s 门店=%s(%s)'%(x.get('id'),x.get('brand'),x.get('storeName'),x.get('storeId')))
PY

echo ""
echo "===== 2. 诊断接口（可见范围修复后应通）====="
curl -s -b $J "$B/merchant/api/geo/diagnose?projectId=5" -o /tmp/dg.json
python3 - <<'PY'
import json
d=json.load(open('/tmp/dg.json',encoding='utf-8'))
print('success=',d.get('success'),'error=',d.get('error'),'runId=',d.get('runId'),'结论=',len(d.get('list',[])))
PY

echo ""
echo "===== 3. 工单列表（生成前）====="
curl -s -b $J "$B/merchant/api/geo/issues?projectId=5" -o /tmp/is0.json
python3 -c "
import json; d=json.load(open('/tmp/is0.json',encoding='utf-8'))
print('success=',d.get('success'),'条数=',len(d.get('list',[])))
"

echo ""
echo "===== 4. 生成工单（第一次，应 created=5）====="
curl -s -b $J -X POST "$B/merchant/api/geo/issues/generate?projectId=5"; echo ""

echo ""
echo "===== 5. 再生成一次（应 created=0，全部去重跳过）====="
curl -s -b $J -X POST "$B/merchant/api/geo/issues/generate?projectId=5"; echo ""

echo ""
echo "===== 6. 工单列表（生成后，字段应含 title/level/page）====="
curl -s -b $J "$B/merchant/api/geo/issues?projectId=5" -o /tmp/is1.json
python3 - <<'PY'
import json
d=json.load(open('/tmp/is1.json',encoding='utf-8'))
L=d.get('list',[])
print('success=',d.get('success'),'条数=',len(L))
for x in L:
    print('  [%s] %s | page=%s | status=%s | %s'%(x.get('level'),x.get('title'),x.get('page'),x.get('status'),str(x.get('created_at'))[:16]))
    print('        ',str(x.get('action'))[:90])
PY

echo ""
echo "===== 7. 页面 HTTP 码（应全 200）====="
for p in /merchant/ai/geo /merchant/ai/geo-diagnose /merchant/ai/geo-questions /merchant/ai/geo-sources /merchant/ai/geo-knowledge /merchant/ai/geo-inspect /merchant/ai/geo-leads /merchant/ai/monitor; do
  code=$(curl -s -o /dev/null -w "%{http_code}" -b $J "$B$p")
  echo "  $code  $p"
done

echo ""
echo "===== 8. 异常入参（应返回可读错误而非 500）====="
curl -s -b $J -X POST "$B/merchant/api/geo/issues/generate"; echo ""
curl -s -b $J -X POST "$B/merchant/api/geo/issues/generate?projectId=99999"; echo ""
echo "DONE"
