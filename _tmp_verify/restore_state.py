#!/usr/bin/env python3
"""收尾：把 id=8 恢复成原状 INACTIVE，并核对最终库状态"""
import json, urllib.request

BASE = "http://127.0.0.1:8090"


def login():
    req = urllib.request.Request(
        BASE + "/merchant/api/app/login",
        data=json.dumps({"username": "li", "password": "123123"}).encode(),
        headers={"Content-Type": "application/json"}, method="POST")
    return json.load(urllib.request.urlopen(req)).get("token", "")


tok = login()
req = urllib.request.Request(
    BASE + "/merchant/api/app/products/shelf",
    data=json.dumps({"productId": 8, "action": "OFF"}).encode(),
    headers={"Authorization": "Bearer " + tok, "Content-Type": "application/json"},
    method="POST")
print(json.dumps(json.load(urllib.request.urlopen(req)), ensure_ascii=False))
