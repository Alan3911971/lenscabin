#!/bin/bash
# 营销 Agent 闭环验证（服务器本地跑，走 127.0.0.1:8090 直连，避开公网波动）
# 用法: bash verify_marketing.sh
set -u
B="http://127.0.0.1:8090"
CK=/tmp/mk_ck.txt
rm -f "$CK" /tmp/mk_task.json

echo "===== 1. 登录门店后台 ====="
code=$(curl -s -o /dev/null -w "%{http_code}" -c "$CK" -b "$CK" \
  -d "username=sjdz&password=admin321" "$B/merchant/login")
echo "login http=$code (302 或 200 都算通过)"

echo
echo "===== 2. 数字员工中心页面（含营销 tab）====="
curl -s -b "$CK" -o /tmp/mk_page.html -w "page http=%{http_code} size=%{size_download}\n" \
  "$B/merchant/ai/pipeline?tab=marketing"
echo "tab-marketing 出现次数: $(grep -c 'id="tab-marketing"' /tmp/mk_page.html)"
echo "tabbtn-marketing 出现次数: $(grep -c 'id="tabbtn-marketing"' /tmp/mk_page.html)"
echo "营销卡片出现次数: $(grep -c "showDetail('marketing')" /tmp/mk_page.html)"
echo "mkRun 函数出现次数: $(grep -c 'function mkRun' /tmp/mk_page.html)"

echo
echo "===== 3. 通道实况 ====="
curl -s -b "$CK" "$B/merchant/api/ai/marketing/channels"
echo

echo
echo "===== 4. 提交营销任务 ====="
RESP=$(curl -s -b "$CK" -H "Content-Type: application/json" \
  -d '{"goal":"帮我把配镜满一年的老客叫回来，提醒他们复查度数"}' \
  "$B/merchant/api/ai/marketing/run")
echo "$RESP"
TID=$(echo "$RESP" | sed -n 's/.*"taskId":\([0-9]*\).*/\1/p')
echo "taskId=$TID"
if [ -z "$TID" ]; then echo "提交失败，后面的跳过"; exit 1; fi

echo
echo "===== 5. 轮询结果 ====="
for i in $(seq 1 100); do
  sleep 3
  R=$(curl -s -b "$CK" "$B/merchant/api/ai/marketing/task/$TID")
  ST=$(echo "$R" | sed -n 's/.*"status":"\([A-Z_]*\)".*/\1/p' | head -1)
  echo "[$((i*3))s] status=$ST"
  if [ "$ST" != "PROCESSING" ]; then
    echo "$R" > /tmp/mk_task.json
    break
  fi
done
if [ ! -f /tmp/mk_task.json ]; then
  echo "!!! 300 秒内未收敛，任务仍卡在 PROCESSING（这是真问题，不是脚本问题）"
  exit 2
fi

echo
echo "===== 6. 输出（answer）====="
python3 - <<'PY'
import json,io
try:
    d=json.load(io.open('/tmp/mk_task.json',encoding='utf-8'))
except Exception as e:
    print('读不到任务结果:', e); raise SystemExit
print('status   :', d.get('status'))
print('stopReason:', d.get('stopReason'))
print('tokens   :', d.get('tokens'), ' elapsed:', d.get('elapsedMs'), 'ms')
print('--- answer ---')
print(d.get('answer'))
print('--- pending ---')
for p in d.get('pending', []):
    print('['+str(p['index'])+'] tool='+p['tool'])
    print(p['confirmText'])
    print('args=', json.dumps(p['args'], ensure_ascii=False))
print('--- trace ---')
print(d.get('trace'))
PY
