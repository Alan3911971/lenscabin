# -*- coding: utf-8 -*-
"""按钮绑定审计：登录生产，拉 pipeline 页，核对每个 onclick 函数是否都有定义。
零副作用：只做 GET，不点任何有写操作的按钮。"""
import http.cookiejar, urllib.request, urllib.parse, re, io, sys, json, os

BASE = "http://127.0.0.1:18090/merchant"
USER, PWD = "sjdz", "admin321"
UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) btn-audit/1.0"

cj = http.cookiejar.CookieJar()
op = urllib.request.build_opener(urllib.request.HTTPCookieProcessor(cj))
op.addheaders = [("User-Agent", UA)]


def get(path):
    r = op.open(BASE + path, timeout=20)
    return r.getcode(), r.geturl(), r.read().decode("utf-8", "ignore")


code, url, html = get("/login")
print("login page:", code)

m = re.search(r'action="(/merchant/login;jsessionid=[^"]+)"', html)
action = m.group(1) if m else "/merchant/login"
data = urllib.parse.urlencode({"username": USER, "password": PWD}).encode()
req = urllib.request.Request("http://127.0.0.1:18090" + action, data=data,
                             headers={"User-Agent": UA,
                                      "Content-Type": "application/x-www-form-urlencoded"})
try:
    r = op.open(req, timeout=20)
    final_url, body = r.geturl(), r.read().decode("utf-8", "ignore")
except urllib.error.HTTPError as e:
    final_url, body = e.geturl(), e.read().decode("utf-8", "ignore")
print("login post ->", final_url, "cookies:", len(list(cj)))
logged = "login" not in final_url
print("logged_in:", logged)
if not logged:
    print(body[:500])
    sys.exit(1)

code, url, ph = get("/ai/pipeline")
print("pipeline page:", code, "len:", len(ph))
io.open("_pipeline_live.html", "w", encoding="utf-8").write(ph)

# 1) 提取所有 onclick / onchange / onsubmit 里调用的函数名
handlers = re.findall(r'\son(?:click|change|submit|input|mouseover|mouseout)\s*=\s*"([^"]+)"', ph)
fns = set()
for h in handlers:
    for f in re.findall(r'([A-Za-z_$][\w$]*)\s*\(', h):
        fns.add(f)
# 排除内置/关键字
BUILTIN = {"if", "for", "while", "this", "return", "alert", "console", "event",
           "parseInt", "String", "Number", "Array", "Object", "Math", "JSON",
           "function", "typeof", "setTimeout", "encodeURIComponent", "decodeURIComponent"}
fns = {f for f in fns if f not in BUILTIN}
print("\nhandler 函数总数:", len(fns))

# 2) 提取页面里定义过的函数
defs = set(re.findall(r'function\s+([A-Za-z_$][\w$]*)\s*\(', ph))
defs |= set(re.findall(r'(?:window\.|var\s+|let\s+|const\s+)?([A-Za-z_$][\w$]*)\s*=\s*function', ph))
defs |= set(re.findall(r'window\.([A-Za-z_$][\w$]*)\s*=', ph))

missing = sorted(f for f in fns if f not in defs)
print("已定义函数:", len(defs))
print("\n=== 缺失定义（点了会报错） ===")
print("\n".join(missing) if missing else "(无，全部有定义)")

# 3) 列出页面上的可点击元素（按钮/链接），供逐项点测
items = []
for mm in re.finditer(r'<(button|a)\b([^>]*)>(.*?)</(?:button|a)>', ph, re.S):
    tag, attrs, inner = mm.group(1), mm.group(2), mm.group(3)
    txt = re.sub(r'<[^>]+>', '', inner)
    txt = re.sub(r'\s+', ' ', txt).strip()[:20]
    onclick = re.search(r'onclick\s*=\s*"([^"]*)"', attrs)
    href = re.search(r'href\s*=\s*"([^"]*)"', attrs)
    if not txt and not onclick:
        continue
    items.append({"tag": tag, "text": txt,
                  "onclick": (onclick.group(1) if onclick else "")[:40],
                  "href": (href.group(1) if href else "")[:30]})
print("\n可点击元素总数:", len(items))
seen = set()
uniq = []
for it in items:
    k = (it["text"], it["onclick"], it["href"])
    if k in seen:
        continue
    seen.add(k)
    uniq.append(it)
print("去重后:", len(uniq))
for i, it in enumerate(uniq[:60], 1):
    print("%2d [%s] %-20s onclick=%-40s href=%s" % (i, it["tag"], it["text"], it["onclick"], it["href"]))
json.dump(uniq, io.open("_btn_list.json", "w", encoding="utf-8"), ensure_ascii=False, indent=1)
