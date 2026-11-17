#!/usr/bin/env python3
"""验证消费者商城可见性翻转：上架前无 → 上架 → 有 → 下架恢复 → 无"""
import json, urllib.request

MERCHANT = "http://127.0.0.1:8090"
SITE = "http://127.0.0.1:8081"


def login():
    req = urllib.request.Request(
        MERCHANT + "/merchant/api/app/login",
        data=json.dumps({"username": "li", "password": "123123"}).encode(),
        headers={"Content-Type": "application/json"}, method="POST")
    return json.load(urllib.request.urlopen(req)).get("token", "")


def shelf(token, product_id, action):
    req = urllib.request.Request(
        MERCHANT + "/merchant/api/app/products/shelf",
        data=json.dumps({"productId": product_id, "action": action}).encode(),
        headers={"Authorization": "Bearer " + token, "Content-Type": "application/json"},
        method="POST")
    return json.load(urllib.request.urlopen(req))


def frames_has_id8():
    d = json.load(urllib.request.urlopen(SITE + "/api/v1/glasses/frames?page=1&limit=100"))
    items = d.get("data") or d.get("list") or d.get("items") or []
    return len(items), any(x.get("id") == 8 for x in items)


if __name__ == "__main__":
    tok = login()
    n, has = frames_has_id8()
    print("上架前: total=%s id=8可见=%s" % (n, has))
    r = shelf(tok, 8, "ON")
    print("执行ON:", r.get("success"), r.get("status"))
    n, has = frames_has_id8()
    print("上架后: total=%s id=8可见=%s" % (n, has))
    r = shelf(tok, 8, "OFF")
    print("执行OFF:", r.get("success"), r.get("status"))
    n, has = frames_has_id8()
    print("下架后: total=%s id=8可见=%s" % (n, has))
