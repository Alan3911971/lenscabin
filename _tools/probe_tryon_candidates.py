#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
试戴候选实测探针：按线上两种协议（ark 同构 / qwen_chat）打真实生成请求，
逐候选输出 HTTP 码、耗时、是否拿到图，并额外验证「同一把 key 是否跨模型可用」。

只读数据库取 key，不改任何配置；不写库、不扣门店额度。
"""
import base64
import json
import subprocess
import sys
import time
import urllib.error
import urllib.request

GW = "https://aigw.telecomjs.com/v1/images/generations"
IMG = "/opt/lenscabin/uploads/tryon/20260917/cce561d867e843b094cc878d61dedcc7.jpg"
PROMPT = ("给图中人物配上一副黑色方框眼镜，自然贴合面部，镜框对齐眼眶，鼻托落在鼻梁，"
          "保持人物五官、脸型、发型、衣服、背景、光线不变，原生照片质感。")


def key(name):
    out = subprocess.run(
        ["mysql", "--defaults-file=/root/.my.cnf", "lenscabin_com", "-N", "-e",
         "SELECT config_value FROM lc_saas_config WHERE config_key='%s'" % name],
        capture_output=True, text=True)
    return out.stdout.strip()


def data_uri():
    with open(IMG, "rb") as f:
        return "data:image/jpeg;base64," + base64.b64encode(f.read()).decode()


def call(model, api_key, protocol, uri, timeout=180):
    if protocol == "qwen_chat":
        body = {"model": model, "input": {"messages": [{"role": "user", "content": [
            {"image": uri}, {"text": PROMPT}]}]}}
    else:
        body = {"model": model, "prompt": PROMPT, "image": uri,
                "size": "2048x2048", "response_format": "url"}
    req = urllib.request.Request(
        GW, data=json.dumps(body).encode(),
        headers={"Content-Type": "application/json", "Authorization": "Bearer " + api_key})
    t0 = time.time()
    try:
        with urllib.request.urlopen(req, timeout=timeout) as r:
            raw = r.read().decode("utf-8", "replace")
            cost = time.time() - t0
            node = json.loads(raw)
            if protocol == "qwen_chat":
                content = node.get("output", {}).get("choices", [{}])[0].get("message", {}).get("content", [])
                img = next((c.get("image") for c in content if isinstance(c, dict) and c.get("image")), None)
            else:
                data = node.get("data") or []
                img = (data[0].get("url") or data[0].get("b64_json")) if data else None
            return {"http": r.status, "ok": bool(img), "sec": round(cost, 1),
                    "img": (img[:60] + "...") if img and len(img) > 60 else img}
    except urllib.error.HTTPError as e:
        return {"http": e.code, "ok": False, "sec": round(time.time() - t0, 1),
                "err": e.read().decode("utf-8", "replace")[:220]}
    except Exception as e:
        return {"http": -1, "ok": False, "sec": round(time.time() - t0, 1), "err": "%s: %s" % (type(e).__name__, e)}


def main():
    uri = data_uri()
    print("测试图 %s, dataURI %d 字节" % (IMG, len(uri)), flush=True)

    # A 组：每个候选配自己的 key（线上真实走法）
    a_tests = [
        (1, "Doubao-seedream-4.5",         "tryon.zy.cand1.key", "ark"),
        (2, "Doubao-seedream-4.0",         "tryon.zy.cand2.key", "ark"),
        (3, "doubao-seedream-5.0-pro-0724", "tryon.zy.cand3.key", "ark"),
        (4, "qwen-image-2.0-pro",          "tryon.zy.cand4.key", "qwen_chat"),
        (5, "Doubao-seedream-5.0-lite",    "tryon.zy.cand5.key", "ark"),
        (6, "Wan2.6-Image",                "tryon.zy.cand6.key", "ark"),
    ]
    print("\n===== A 组：候选 + 自配 key =====", flush=True)
    a_res = {}
    for order, model, kref, proto in a_tests:
        k = key(kref)
        r = call(model, k, proto, uri)
        a_res[order] = dict(model=model, keyRef=kref, protocol=proto, **r)
        print("rank%d %-28s %-9s %s" % (order, model, proto,
              json.dumps(r, ensure_ascii=False)), flush=True)

    # B 组：用已验证可用的 cand3 key 打其它模型（判断 key 是否跨模型通用）
    print("\n===== B 组：cand3(5.0-pro) 的 key 打其它模型 =====", flush=True)
    k3 = key("tryon.zy.cand3.key")
    b_res = {}
    for model in ("Doubao-seedream-4.0", "Doubao-seedream-5.0-lite", "Wan2.6-Image"):
        r = call(model, k3, "ark", uri)
        b_res[model] = r
        print("%-28s %s" % (model, json.dumps(r, ensure_ascii=False)), flush=True)

    with open("/tmp/probe_result.json", "w", encoding="utf-8") as f:
        json.dump({"a": a_res, "b": b_res}, f, ensure_ascii=False, indent=1)
    print("\n结果已写 /tmp/probe_result.json", flush=True)


if __name__ == "__main__":
    main()
