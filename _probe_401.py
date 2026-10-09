# -*- coding: utf-8 -*-
"""验证：会话失效（未登录/重启后）时，接口返回的到底是 JSON 401 还是登录页 HTML。
这决定了前端 "Unexpected token '<'" 的根因。只读。"""
import urllib.request, urllib.error, ssl, json

ssl._create_default_https_context = ssl._create_unverified_context
op = urllib.request.build_opener(urllib.request.ProxyHandler({}))  # 无 cookie

for path in ["/merchant/api/ai/pipeline/list",
             "/merchant/api/ai/pipeline/publish-config",
             "/merchant/api/wx/accounts"]:
    url = "https://lenscabin.com" + path
    req = urllib.request.Request(url, headers={"Accept": "application/json",
                                               "X-Requested-With": "XMLHttpRequest"})
    try:
        with op.open(req, timeout=25) as r:
            body = r.read()
            print("[%s] %s\n   ct=%s  len=%d" % (r.status, path, r.headers.get("Content-Type"), len(body)))
            print("   最终URL:", r.geturl())
            print("   body:", body[:120].decode("utf-8", "replace").replace("\n", " "))
    except urllib.error.HTTPError as e:
        b = e.read()
        print("[%s] %s ct=%s" % (e.code, path, e.headers.get("Content-Type")))
        print("   body:", b[:120].decode("utf-8", "replace").replace("\n", " "))
    print()
