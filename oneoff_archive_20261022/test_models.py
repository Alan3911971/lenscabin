# 密钥已移除（2026-11-10），执行前请用环境变量注入，勿再写字面量
import json
import urllib.request
import urllib.error

url = "http://lingdie.com:20128/v1/chat/completions"
api_key = "__REDACTED_f5fc6470__"

models = [
    "high-availability",
    "qwen3.7-max",
    "qwen-max",
    "qwen-plus",
    "qwen-turbo",
    "deepseek-v3",
    "deepseek-chat",
    "doubao-pro-32k",
    "gpt-4o-mini",
    "kimi"
]

for model in models:
    payload = {
        "model": model,
        "messages": [{"role": "user", "content": "hi"}],
        "max_tokens": 20
    }
    req = urllib.request.Request(url, data=json.dumps(payload).encode('utf-8'), headers={
        'Content-Type': 'application/json',
        'Authorization': 'Bearer ' + api_key
    })
    try:
        resp = urllib.request.urlopen(req, timeout=30)
        body = json.loads(resp.read().decode('utf-8'))
        content = body.get('choices', [{}])[0].get('message', {}).get('content', '')
        print(f"{model}: SUCCESS -> {content[:40]}")
    except urllib.error.HTTPError as e:
        err = e.read().decode('utf-8')[:120]
        print(f"{model}: HTTP {e.code} -> {err}")
    except Exception as e:
        print(f"{model}: ERROR -> {e}")
