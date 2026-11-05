#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
生产端到端试戴：POST http://127.0.0.1:8081/api/v1/tryon/studio/generate
走 HuoshanTryonService.tryOn() -> 候选梯队，不传 storeId（不扣门店额度）。
只读一张本地测试照片，不改任何数据。
"""
import base64
import json
import subprocess
import sys
import time
import urllib.error
import urllib.request

URL = "http://127.0.0.1:8081/api/v1/tryon/studio/generate"
IMG = "/opt/lenscabin/uploads/tryon/20260917/cce561d867e843b094cc878d61dedcc7.jpg"
PRODUCT_ID = 2


def main():
    tag = sys.argv[1] if len(sys.argv) > 1 else "run"
    with open(IMG, "rb") as f:
        b64 = base64.b64encode(f.read()).decode()
    body = json.dumps({"productId": PRODUCT_ID, "photoBase64": b64}).encode()
    req = urllib.request.Request(URL, data=body, headers={"Content-Type": "application/json"})
    t0 = time.time()
    try:
        with urllib.request.urlopen(req, timeout=240) as r:
            raw = r.read().decode("utf-8", "replace")
            sec = round(time.time() - t0, 1)
            node = json.loads(raw)
            print("[%s] HTTP %s  %ss  success=%s requestId=%s" % (
                tag, r.status, sec, node.get("success"), node.get("requestId")), flush=True)
            if node.get("success"):
                img = node.get("resultImage") or ""
                print("   resultImage=%s (%d 字节)" % (img[:90], len(img)), flush=True)
            else:
                print("   message=%s" % node.get("message"), flush=True)
    except urllib.error.HTTPError as e:
        print("[%s] HTTP %s  %ss  body=%s" % (tag, e.code, round(time.time() - t0, 1),
                                             e.read().decode("utf-8", "replace")[:300]), flush=True)
        sys.exit(1)


if __name__ == "__main__":
    main()
