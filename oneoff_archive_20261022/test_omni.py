# 密钥已移除（2026-11-10），执行前请用环境变量注入，勿再写字面量
import json
import urllib.request

url = "http://lingdie.com:20128/v1/chat/completions"
api_key = "__REDACTED_f5fc6470__"

payload = {
    "model": "high-availability",
    "messages": [{"role": "user", "content": "请用一句话介绍你自己"}],
    "max_tokens": 100
}

req = urllib.request.Request(url, data=json.dumps(payload).encode('utf-8'), headers={
    'Content-Type': 'application/json',
    'Authorization': 'Bearer ' + api_key
})

try:
    resp = urllib.request.urlopen(req, timeout=60)
    body = json.loads(resp.read().decode('utf-8'))
    print("SUCCESS")
    print(body.get('choices', [{}])[0].get('message', {}).get('content', '')[:200])
    print("model:", body.get('model'))
except urllib.error.HTTPError as e:
    print("HTTP ERROR:", e.code)
    print(e.read().decode('utf-8')[:500])
except Exception as e:
    print("ERROR:", e)
