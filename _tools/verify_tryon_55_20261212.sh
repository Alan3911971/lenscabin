#!/bin/bash
# 对比验证：doubao-seedream-5.5（配 sk-EYq1 这把 key）与 doubao-seedream-5-pro（配 sk-4rZ3 key）
# 目的：确认 5.5 到底是「无授权」还是「有授权但出图失败」，再决定候选梯队的正确配对
set -u
DB="mysql --defaults-file=/root/.my.cnf lenscabin_com"

echo "===== 0. 准备真实图片 ====="
curl -s -m 40 -o /tmp/v_person.jpg "https://lenscabin.com/uploads/tryon/20261125/9ec22a69c50d4fa288c3cbcc006b2399.jpg"
curl -s -m 40 -o /tmp/v_frame.jpg  "https://lenscabin.com/uploads/round_229.jpg"
ls -l /tmp/v_person.jpg /tmp/v_frame.jpg 2>/dev/null | awk '{print "  ", $5, $9}'

python3 - <<'PY'
import base64, json
def d(p):
    return 'data:image/jpeg;base64,' + base64.b64encode(open(p,'rb').read()).decode()
prompt = ('图1是人物自拍，图2是眼镜产品图。将图2中的眼镜精确佩戴到图1人物脸上：'
          '镜框对齐眼眶，鼻托落在鼻梁，透视角度与脸型匹配。'
          '保持人物五官、脸型、发型、衣服、背景、光线不变。')
for tag in ('55', '5pro'):
    body = {'model': 'doubao-seedream-5.5' if tag == '55' else 'doubao-seedream-5-pro',
            'prompt': prompt,
            'image': [d('/tmp/v_person.jpg'), d('/tmp/v_frame.jpg')],
            'size': '2048x2048', 'response_format': 'url', 'watermark': False}
    s = json.dumps(body)
    open('/tmp/v_body_%s.json' % tag, 'w', encoding='utf-8').write(s)
    print('  %s 请求体 %.1f MB' % (tag, len(s)/1024/1024))
PY

run_one() {
  TAG=$1; MODEL=$2; KEY=$3
  echo
  echo "===== $TAG : model=$MODEL key=${KEY:0:9}...${KEY: -4} ====="
  code=$(curl -s -m 180 -o /tmp/v_out_$TAG.json -w "%{http_code}" -X POST \
    "https://aigw.telecomjs.com/v1/images/generations" \
    -H "Authorization: Bearer $KEY" -H "Content-Type: application/json" \
    -d @/tmp/v_body_$TAG.json)
  echo "  http=$code"
  python3 - "$TAG" <<'PY'
import json, sys
tag = sys.argv[1]
try:
    d = json.load(open('/tmp/v_out_%s.json' % tag, encoding='utf-8'))
except Exception as e:
    print('  响应无法解析:', e); raise SystemExit
if d.get('data'):
    u = d['data'][0].get('url') or ''
    print('  ✅ 出图成功')
    print('  url:', u[:110])
    open('/tmp/v_url_%s.txt' % tag, 'w').write(u)
elif 'error' in d:
    print('  ❌ 错误:', json.dumps(d['error'], ensure_ascii=False)[:300])
else:
    print('  原始:', json.dumps(d, ensure_ascii=False)[:300])
PY
}

K55=$($DB -N -r -s -e "SELECT config_value FROM lc_saas_config WHERE config_key='geo.provider.list';" 2>/dev/null | python3 -c '
import json,sys
for p in json.load(sys.stdin):
    for m in p.get("models",[]):
        if m.get("code")=="doubao-seedream-5.5":
            print(m.get("apiKey")); raise SystemExit
')
K5P=$($DB -N -r -s -e "SELECT config_value FROM lc_saas_config WHERE config_key='tryon.zy.cand3.key';" 2>/dev/null | tr -d '\r\n')
echo "K55=${K55:0:9}...${K55: -4}  K5P=${K5P:0:9}...${K5P: -4}"

run_one 55  "doubao-seedream-5.5"    "$K55"
run_one 5pro "doubao-seedream-5-pro" "$K5P"

echo
echo "===== 结果图 ====="
for t in 55 5pro; do
  if [ -s /tmp/v_url_$t.txt ]; then
    curl -s -m 60 -o /tmp/v_res_$t.jpg "$(cat /tmp/v_url_$t.txt)"
    echo "  $t -> $(ls -l /tmp/v_res_$t.jpg | awk '{print $5}') bytes"
  fi
done
