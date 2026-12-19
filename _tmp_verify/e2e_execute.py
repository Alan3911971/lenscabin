#!/usr/bin/env python3
"""E2E：执行待确认上架 -> 验库 -> 验消费者端 -> 重复执行应被拒 -> 下架恢复"""
import json, urllib.request

BASE = "http://127.0.0.1:8090"


def login():
    req = urllib.request.Request(
        BASE + "/merchant/api/app/login",
        data=json.dumps({"username": "li", "password": "123123"}).encode(),
        headers={"Content-Type": "application/json"}, method="POST")
    return json.load(urllib.request.urlopen(req)).get("token", "")


def call(path, token, body=None):
    data = json.dumps(body).encode() if body is not None else None
    req = urllib.request.Request(BASE + path, data=data, headers={
        "Authorization": "Bearer " + token,
        "Content-Type": "application/json"}, method="POST" if data else "GET")
    return json.load(urllib.request.urlopen(req))


if __name__ == "__main__":
    tid = json.load(open("/tmp/last_chat.json"))["taskId"]
    tok = login()
    print("== 1) 执行待确认动作 taskId=%s index=0 ==" % tid)
    r = call("/merchant/api/app/ai/agent/pending/execute", tok, {"taskId": tid, "index": 0})
    print(json.dumps(r, ensure_ascii=False)[:400])
    print("== 2) 重复执行（应被乐观并发拒绝）==")
    r2 = call("/merchant/api/app/ai/agent/pending/execute", tok, {"taskId": tid, "index": 0})
    print(json.dumps(r2, ensure_ascii=False)[:200])
    print("== 3) 直接端点下架恢复（productShelf OFF）==")
    r3 = call("/merchant/api/app/products/shelf", tok, {"productId": 8, "action": "OFF"})
    print(json.dumps(r3, ensure_ascii=False)[:300])
