# -*- coding: utf-8 -*-
"""探测生产创作流水线：登录 -> 拉 list 接口 -> 看任务数据与步骤字段"""
import http.cookiejar, urllib.request, urllib.parse, re, json, io

BASE = "http://127.0.0.1:18090"
UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) probe/1.0"
cj = http.cookiejar.CookieJar()
op = urllib.request.build_opener(urllib.request.HTTPCookieProcessor(cj))
op.addheaders = [("User-Agent", UA)]


def get(path, timeout=25):
    return op.open(BASE + path, timeout=timeout)


# 登录
h = get("/merchant/login").read().decode("utf-8", "ignore")
m = re.search(r'action="([^"]*login[^"]*)"', h)
action = m.group(1) if m else "/merchant/login"
if not action.startswith("http"):
    action = BASE + action
data = urllib.parse.urlencode({"username": "sjdz", "password": "admin321"}).encode()
try:
    r = op.open(urllib.request.Request(action, data=data), timeout=25)
    print("login ->", r.getcode(), r.geturl()[:90])
except Exception as e:
    print("login ->", getattr(e, "code", "?"), str(e)[:100])

# list 接口
try:
    rr = get("/merchant/api/ai/pipeline/list")
    txt = rr.read().decode("utf-8", "ignore")
    print("list ->", rr.getcode(), "len", len(txt))
    try:
        j = json.loads(txt)
        print("success:", j.get("success"))
        lst = j.get("data") or j.get("list") or []
        print("任务数:", len(lst) if isinstance(lst, list) else type(lst))
        if isinstance(lst, list) and lst:
            t = lst[0]
            print("第一条字段:", sorted(t.keys()))
            print("第一条摘要:", json.dumps({k: str(v)[:60] for k, v in t.items()},
                                            ensure_ascii=False)[:700])
            io.open("_probe_task.json", "w", encoding="utf-8").write(
                json.dumps(lst, ensure_ascii=False, default=str))
    except Exception as e:
        print("非JSON:", txt[:300])
except Exception as e:
    print("list ERR", getattr(e, "code", "?"), str(e)[:150])
