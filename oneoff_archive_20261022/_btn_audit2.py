# -*- coding: utf-8 -*-
"""第二轮校验：弹窗 id 是否存在、GET 接口连通性。零副作用，只做 GET。"""
import http.cookiejar, urllib.request, urllib.parse, re, io, sys

BASE = "http://127.0.0.1:18090/merchant"
cj = http.cookiejar.CookieJar()
op = urllib.request.build_opener(urllib.request.HTTPCookieProcessor(cj))
op.addheaders = [("User-Agent", "Mozilla/5.0 audit2/1.0")]

h = op.open(BASE + "/login", timeout=20).read().decode("utf-8", "ignore")
m = re.search(r'action="(/merchant/login;jsessionid=[^"]+)"', h)
a = m.group(1) if m else "/merchant/login"
req = urllib.request.Request("http://127.0.0.1:18090" + a,
                             data=urllib.parse.urlencode({"username": "sjdz", "password": "admin321"}).encode())
try:
    op.open(req, timeout=20)
except Exception:
    pass

ph = op.open(BASE + "/ai/pipeline", timeout=25).read().decode("utf-8", "ignore")
io.open("_pipeline_live.html", "w", encoding="utf-8").write(ph)

# 1) closeModal('xxx') 的 id 是否存在于 DOM
ids = set(re.findall(r'id="([^"]+)"', ph))
ids |= set(re.findall(r"id='([^']+)'", ph))
called = sorted(set(re.findall(r"closeModal\(['\"]([^'\"]+)['\"]\)", ph)))
called += sorted(set(re.findall(r"getElementById\(['\"]([^'\"]+)['\"]\)", ph)))
missing = sorted(set(x for x in called if x not in ids))
print("=== closeModal/getElementById 引用的 id 总数:", len(set(called)))
print("=== DOM 中找不到的 id（点了会静默失败） ===")
print("\n".join(missing) if missing else "(无，全部存在)")

# 2) GET 接口连通性
gets = ["/api/ai/pipeline/list", "/api/platform-accounts",
        "/api/agent-team/staffs?teamKey=wechat", "/api/agent-team/staffs?teamKey=qq"]
print("\n=== GET 接口探测 ===")
for p in gets:
    try:
        r = op.open("http://127.0.0.1:18090" + BASE[len("http://127.0.0.1:18090"):] + p, timeout=20)
        body = r.read().decode("utf-8", "ignore")
        print(" %-45s %s  len=%d  %s" % (p, r.getcode(), len(body), body[:60].replace("\n", " ")))
    except Exception as e:
        print(" %-45s ERR %s" % (p, getattr(e, "code", str(e)[:50])))

# 3) 页面 JS 错误风险：全局语法自检（提取 script 块）
blocks = re.findall(r"<script[^>]*>(.*?)</script>", ph, re.S)
io.open("_tmp_live_check.js", "w", encoding="utf-8").write("\n;\n".join(blocks))
print("\nscript blocks:", len(blocks), "已导出 _tmp_live_check.js 供 node --check")
