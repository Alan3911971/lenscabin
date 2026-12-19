#!/usr/bin/env python3
"""发版后京东 style 端到端验收：登录 -> draft(含风格太阳镜) -> 检查 style 字段。"""
import json
import urllib.request

BASE = "http://127.0.0.1:8090"

def post(path, body, token=None):
    data = json.dumps(body).encode("utf-8")
    headers = {"Content-Type": "application/json"}
    if token:
        headers["Authorization"] = "Bearer " + token
    req = urllib.request.Request(BASE + path, data=data, headers=headers, method="POST")
    with urllib.request.urlopen(req, timeout=120) as r:
        return json.loads(r.read().decode("utf-8"))

# 登录（按规矩只试一次）
login = post("/merchant/api/app/login", {"username": "li", "password": "123123"})
token = (login.get("data") or {}).get("token") or login.get("token") or ""
if not token:
    print("LOGIN_NO_TOKEN", json.dumps(login, ensure_ascii=False)[:300])
    raise SystemExit(0)
print("LOGIN_OK token_len=%d" % len(token))

# 用京东清单里的真实型号 + 独立"风格"字段
draft = post("/merchant/api/app/product-intake/draft", {
    "text": "1945 C9-2 太阳镜 黑框 运动风 京东价239 镜片1.60防蓝光"
}, token=token)
print("success=", draft.get("success"))
s = json.dumps(draft, ensure_ascii=False)
print("has_style_key=", '"style"' in s)
print("has_frame_style=", "frame_style" in s)
print("message=", draft.get("message", "")[:200])
print("PAYLOAD_HEAD=", s[:1200])
