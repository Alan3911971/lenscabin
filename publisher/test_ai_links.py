# -*- coding: utf-8 -*-
"""测通 AI 调用链路：OmniRoute vs 火山方舟"""
import json, urllib.request, time

def try_call(name, url, key, model, prompt):
    body = json.dumps({
        "model": model,
        "messages": [{"role": "user", "content": prompt}],
        "max_tokens": 100,
        "temperature": 0.7,
    }).encode()
    req = urllib.request.Request(url, data=body, headers={
        "Content-Type": "application/json",
        "Authorization": "Bearer " + key,
    })
    t0 = time.time()
    try:
        with urllib.request.urlopen(req, timeout=45) as resp:
            data = json.loads(resp.read().decode())
        msg = data["choices"][0]["message"]["content"]
        print(f"[{name}] OK {time.time()-t0:.1f}s: {msg[:60]}")
        return True
    except Exception as e:
        print(f"[{name}] FAIL {time.time()-t0:.1f}s: {e}")
        return False

p = "请用一句话回复：你好"
# OmniRoute
try_call("OmniRoute", "http://lingdie.com:20128/v1/chat/completions",
         "sk-d57065a6f41ca163-3c5bc7-a476a3b5", "high-availability", p)
# 火山 ark（试几个常见模型名）
for m in ["doubao-1-5-pro-32k-250115", "doubao-seed-1-6-250615", "doubao-1-5-pro-256k-250115"]:
    try_call(f"Ark-{m}", "https://ark.cn-beijing.volces.com/api/v3/chat/completions",
             "f9044644-95c6-40a1-b21a-121bba49421a", m, p)
