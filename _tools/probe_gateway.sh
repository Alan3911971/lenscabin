#!/bin/bash
# 网关模型对比探测：auto vs high-availability，模拟 agent 第4轮的大请求体
cd /root
cat > body.json <<'JSONEOF'
{
  "messages": [
    {"role":"system","content":"你是门店运营官。规则：一次只输出 ACTION 或 FINAL。"},
    {"role":"user","content":"目标：诊断本店近30天经营状况"},
    {"role":"assistant","content":"ACTION: {\"tool\":\"query_sales\",\"args\":{\"days\":30}}"},
    {"role":"user","content":"工具返回：订单数6 成交额1999.01 客单价333.17 热销飞行员款墨镜3单。继续"},
    {"role":"assistant","content":"ACTION: {\"tool\":\"query_inventory\",\"args\":{}}"},
    {"role":"user","content":"工具返回：无低库存商品，在售0款。继续"},
    {"role":"user","content":"现在请输出 FINAL 完整诊断报告，包含三个问题与动作"}
  ],
  "max_tokens": 1800
}
JSONEOF
for M in auto high-availability; do
  echo "===== model=$M ====="
  python3 - "$M" <<'PYEOF'
import json, sys, urllib.request, time
m = sys.argv[1]
body = json.load(open('/root/body.json'))
body['model'] = m
req = urllib.request.Request('http://lingdie.com:20128/v1/chat/completions',
    data=json.dumps(body, ensure_ascii=False).encode(),
    headers={'Content-Type':'application/json','Authorization':'Bearer omniroute'})
t0 = time.time()
try:
    r = urllib.request.urlopen(req, timeout=90)
    d = json.loads(r.read().decode())
    print('HTTP', r.status, 'in', round(time.time()-t0,1), 's | model_used=', d.get('model'))
    print('content:', (d['choices'][0]['message'].get('content') or '')[:200])
except Exception as e:
    detail = ''
    if hasattr(e, 'read'):
        try: detail = e.read().decode()[:300]
        except Exception: pass
    print('FAIL in', round(time.time()-t0,1), 's |', e, '|', detail)
PYEOF
  sleep 3
done
