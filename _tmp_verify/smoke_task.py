#!/usr/bin/env python3
"""服务器端冒烟辅助：读任务详情并打印 trace/answer/pending"""
import sys, json, urllib.request

BASE = "http://127.0.0.1:8090"


def login():
    req = urllib.request.Request(
        BASE + "/merchant/api/app/login",
        data=json.dumps({"username": "li", "password": "123123"}).encode(),
        headers={"Content-Type": "application/json"}, method="POST")
    return json.load(urllib.request.urlopen(req)).get("token", "")


def get(path, token):
    req = urllib.request.Request(BASE + path, headers={"Authorization": "Bearer " + token})
    return json.load(urllib.request.urlopen(req))


if __name__ == "__main__":
    tid = sys.argv[1]
    tok = login()
    d = get("/merchant/api/app/ai/agent/task/" + tid, tok)
    print("status =", d.get("status"), "stop =", d.get("stopReason"))
    print("TRACE:")
    print(d.get("trace"))
    print("ANSWER:")
    print(d.get("answer"))
    p = d.get("pending") or []
    print("pending =", len(p))
    for i, x in enumerate(p):
        print("  [%d]" % i, x.get("tool"), json.dumps(x.get("args"), ensure_ascii=False))
        print("      confirm =", (x.get("confirmText") or "")[:240])
