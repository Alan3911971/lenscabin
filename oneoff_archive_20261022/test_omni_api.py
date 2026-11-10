# 密钥已移除（2026-11-10），执行前请用环境变量注入，勿再写字面量
import urllib.request
import json

data = json.dumps({
    "model": "high-availability",
    "messages": [{"role": "user", "content": "hello"}],
    "max_tokens": 100
}).encode()

req = urllib.request.Request(
    "http://lingdie.com:20128/v1/chat/completions",
    data=data,
    headers={
        "Content-Type": "application/json",
        "Authorization": "Bearer __REDACTED_f5fc6470__"
    }
)

try:
    resp = urllib.request.urlopen(req, timeout=60)
    print("Status:", resp.status)
    print("Response:", resp.read().decode()[:2000])
except urllib.error.HTTPError as e:
    print("HTTP Error:", e.code)
    print("Response:", e.read().decode()[:2000])
except Exception as e:
    print("Error:", e)
