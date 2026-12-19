import json

d = json.load(open("_build_v2/_routes.json", encoding="utf-8"))


def clean(ps):
    out = []
    for p in ps:
        if any(k in p for k in ("api/", ".css", "export", "login", "logout", "unread-count")):
            continue
        if p.endswith("/") or "." in p.split("/")[-1]:
            continue
        out.append(p)
    return out


m, a = clean(d["merchant"]), clean(d["admin"])

script = f"""#!/bin/bash
M=http://127.0.0.1:8090
A=http://127.0.0.1:8089
AH='Host: saas.lenscabin.com'
ck=/tmp/ck_m; rm -f $ck
curl -s -c $ck -o /dev/null -X POST -d "username=admin&password=admin123" "$M/merchant/login"
ck2=/tmp/ck_a; rm -f $ck2
curl -s -c $ck2 -o /dev/null -X POST -H "$AH" -d "username=saas_admin&password=admin123" "$A/admin/login"

empty=0; ok=0
echo "=== 商户端 pv2-title 渲染检查 ==="
for u in {' '.join(m)}; do
  code=$(curl -s -b $ck -o /tmp/t.html -w "%{{http_code}}" "$M/merchant/$u")
  [ "$code" != "200" ] && continue
  if grep -q 'pv2-title' /tmp/t.html; then
    t=$(grep -o '<h1 class="pv2-title"[^>]*>[^<]*' /tmp/t.html | head -1 | sed -E 's/<[^>]*>//g' | tr -d ' ')
    if [ -z "$t" ]; then echo "  [空标题] merchant/$u"; empty=$((empty+1)); else ok=$((ok+1)); fi
  fi
done
echo "  有标题=$ok  空标题=$empty"

empty2=0; ok2=0
echo "=== SaaS 端 pv2-title 渲染检查 ==="
for u in {' '.join(a)}; do
  code=$(curl -s -b $ck2 -H "$AH" -o /tmp/t2.html -w "%{{http_code}}" "$A/admin/$u")
  [ "$code" != "200" ] && continue
  if grep -q 'pv2-title' /tmp/t2.html; then
    t=$(grep -o '<h1 class="pv2-title"[^>]*>[^<]*' /tmp/t2.html | head -1 | sed -E 's/<[^>]*>//g' | tr -d ' ')
    if [ -z "$t" ]; then echo "  [空标题] admin/$u"; empty2=$((empty2+1)); else ok2=$((ok2+1)); fi
  fi
done
echo "  有标题=$ok2  空标题=$empty2"
"""

open("_tools/check_titles.sh", "w", encoding="utf-8", newline="\n").write(script)
print("ok")
