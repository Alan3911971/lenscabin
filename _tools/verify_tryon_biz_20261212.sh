#!/bin/bash
# 真实业务链路验证：POST /api/v1/tryon/studio/generate
# 走的是 HuoshanTryonService.tryOn → 候选梯队 → 智云网关
set -u
DB="mysql --defaults-file=/root/.my.cnf lenscabin_com"

echo "===== 1. 选一个有图的商品 ====="
PID=$($DB -N -r -s -e "SELECT id FROM lc_merchant_product WHERE type='FRAME' AND main_image LIKE 'http%' ORDER BY id ASC LIMIT 1;" 2>/dev/null)
[ -z "$PID" ] && PID=22
echo "  productId=$PID"
$DB -N -r -e "SELECT id,name,LEFT(main_image,70) FROM lc_merchant_product WHERE id=$PID;" 2>/dev/null | sed 's/^/  /'

echo "===== 2. 取会员人脸图 ====="
curl -s -m 40 -o /tmp/g_face.jpg "https://lenscabin.com/uploads/tryon/20261125/9ec22a69c50d4fa288c3cbcc006b2399.jpg"
ls -l /tmp/g_face.jpg | awk '{print "  face:", $5, "bytes"}'

python3 - "$PID" <<'PY'
import base64, json, sys
b = base64.b64encode(open('/tmp/g_face.jpg','rb').read()).decode()
body = {'photoBase64': 'data:image/jpeg;base64,' + b, 'productId': int(sys.argv[1])}
s = json.dumps(body)
open('/tmp/g_body.json','w').write(s)
print('  body %.1f MB' % (len(s)/1024/1024))
PY

echo "===== 3. 调用生成接口 ====="
T0=$(date +%s)
CODE=$(curl -s -m 300 -o /tmp/g_out.json -w "%{http_code}" -X POST \
  "http://127.0.0.1:8081/api/v1/tryon/studio/generate" \
  -H "Content-Type: application/json" -d @/tmp/g_body.json)
T1=$(date +%s)
echo "  http=$CODE  elapsed=$((T1-T0))s"

python3 - <<'PY'
import json
try:
    d = json.load(open('/tmp/g_out.json', encoding='utf-8'))
except Exception as e:
    print('  无法解析:', e, open('/tmp/g_out.json','rb').read()[:200]); raise SystemExit
print('  success:', d.get('success'))
msg = str(d.get('message') or '')
if msg: print('  message:', msg[:300])
ri = d.get('resultImage') or ''
if ri:
    print('  resultImage len:', len(ri), 'prefix:', ri[:60])
    print('  ✅ 业务链路出图成功')
elif d.get('success') is False:
    print('  ❌ 业务链路失败')
PY

echo "===== 4. 对应日志 ====="
tail -c 400000 /opt/lenscabin/logs/api.log | grep -a "AI试戴梯队" | tail -6
