# -*- coding: utf-8 -*-
"""只读探测：用登录态逐个请求页面会用到的 GET 接口，找出返回 HTML（非 JSON）的那个。
不调用任何写接口。"""
import urllib.request, urllib.parse, http.cookiejar, json, ssl

BASE = "https://lenscabin.com/merchant"
jar = http.cookiejar.CookieJar()
op = urllib.request.build_opener(urllib.request.HTTPCookieProcessor(jar), urllib.request.ProxyHandler({}))
ssl._create_default_https_context = ssl._create_unverified_context

# 登录
d = urllib.parse.urlencode({"username": "sjdz", "password": "admin321"}).encode()
r = op.open(urllib.request.Request(BASE + "/login", data=d), timeout=30)
print("登录:", r.status, r.geturl())


def probe(path, label):
    url = BASE + path
    req = urllib.request.Request(url, headers={"Accept": "application/json"})
    try:
        with op.open(req, timeout=30) as rr:
            body = rr.read()
            ct = rr.headers.get("Content-Type", "")
            head = body[:90].decode("utf-8", "replace").replace("\n", " ")
            flag = "  <<< 不是JSON!" if ("json" not in ct) else ""
            print("  [%s] %-52s ct=%s%s" % (rr.status, label, ct, flag))
            if "json" not in ct:
                print("        body:", head)
            return body
    except urllib.error.HTTPError as e:
        body = e.read()
        ct = e.headers.get("Content-Type", "")
        head = body[:90].decode("utf-8", "replace").replace("\n", " ")
        print("  [%s] %-52s ct=%s  <<< HTTP错误" % (e.code, label, ct))
        print("        body:", head)
    except Exception as e:
        print("  [ERR] %-52s %s" % (label, e))


print("\n=== 页面会调用的接口逐个探测（只读）===")
lb = probe("/api/ai/pipeline/list", "GET /api/ai/pipeline/list")
tid = None
if lb:
    try:
        j = json.loads(lb)
        tasks = j.get("data") or []
        if tasks:
            tid = tasks[0].get("taskId")
    except Exception as e:
        print("  解析列表失败:", e)
print("  取到任务:", tid)

if tid:
    probe("/api/ai/pipeline/%s/publish-kit" % tid, "GET /publish-kit")
    probe("/api/ai/pipeline/%s/publish-config" % tid, "GET /publish-config(带id)")
probe("/api/ai/pipeline/publish-config", "GET /publish-config(无id)")
probe("/api/wx/accounts", "GET /api/wx/accounts")
probe("/api/ai/pipeline/agents", "GET /agents")
