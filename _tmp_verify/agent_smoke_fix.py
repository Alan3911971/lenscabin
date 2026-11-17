#!/usr/bin/env python3
"""补测：ORDER 用正确字段 text；REDIRECT/UNAVAILABLE 用长消息走到岗位分支"""
import json
import urllib.request
import urllib.error

BASE = "http://127.0.0.1:8090"


def http(path, token, body=None):
    data = json.dumps(body).encode() if body is not None else None
    req = urllib.request.Request(BASE + path, data=data, headers={
        "Authorization": "Bearer " + token,
        "Content-Type": "application/json"}, method="POST" if data else "GET")
    try:
        return json.load(urllib.request.urlopen(req, timeout=120))
    except urllib.error.HTTPError as e:
        try:
            return json.loads(e.read().decode("utf-8"))
        except Exception:
            return {"http_error": e.code}


def login():
    req = urllib.request.Request(
        BASE + "/merchant/api/app/login",
        data=json.dumps({"username": "li", "password": "123123"}).encode(),
        headers={"Content-Type": "application/json"}, method="POST")
    return json.load(urllib.request.urlopen(req, timeout=30)).get("token", "")


def main():
    tok = login()
    print("== 1) ORDER 走 /ai/text（字段=text），只出草稿卡不建单 ==")
    r = http("/merchant/api/app/ai/text", tok, {
        "text": "王芳 配 1.60折射率防蓝光镜片 左右各400度 钛合金方框镜架 1280元 自取"})
    draft = r.get("draft") or {}
    print("success =", r.get("success"), " draft.id =", draft.get("id"),
          " draftKeys =", sorted(draft.keys())[:8] if draft else None)
    print("resp head:", json.dumps(r, ensure_ascii=False)[:300])

    print("== 2) REDIRECT 5 岗（长消息，应返回岗位级重定向提示且无 taskId）==")
    for code in ["CONTENT", "GEO", "WECHAT", "WXWORK", "TECH"]:
        r = http("/merchant/api/app/ai/agent/chat", tok,
                 {"agentCode": code, "message": "帮我发一条朋友圈文案",
                  "clientMsgId": "smoke1118b-" + code})
        print("[%s] noTaskId=%s resp=%s" % (
            code, r.get("taskId") is None,
            json.dumps(r, ensure_ascii=False)[:180]))

    print("== 3) UNAVAILABLE 2 岗（长消息，应返回未上线提示且无 taskId）==")
    for code in ["FINANCE", "HR"]:
        r = http("/merchant/api/app/ai/agent/chat", tok,
                 {"agentCode": code, "message": "帮我看看这个月的成本",
                  "clientMsgId": "smoke1118b-" + code})
        print("[%s] noTaskId=%s resp=%s" % (
            code, r.get("taskId") is None,
            json.dumps(r, ensure_ascii=False)[:180]))


if __name__ == "__main__":
    main()
