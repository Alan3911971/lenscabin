import json

d = json.load(open("_build_v2/_routes.json", encoding="utf-8"))


def clean(ps):
    out = []
    for p in ps:
        if any(k in p for k in ("api/", ".css", "export", "login", "logout", "unread-count")):
            continue
        if p.endswith("/"):
            continue
        if "." in p.split("/")[-1]:
            continue
        out.append(p)
    return out


m = clean(d["merchant"])
a = clean(d["admin"])

script = f"""#!/bin/bash
M=http://127.0.0.1:8090
A=http://127.0.0.1:8089
AH='Host: saas.lenscabin.com'

echo "=============== 商户后台（{len(m)} 条真实路由） ==============="
ck=/tmp/ck_m; rm -f $ck
curl -s -c $ck -o /dev/null -X POST -d "username=admin&password=admin123" "$M/merchant/login"
M_PAGES="{' '.join(m)}"
ok=0; nolink=0; nopv=0; fail=0; fail_list=""
for u in $M_PAGES; do
  code=$(curl -s -b $ck -o /tmp/p.html -w "%{{http_code}}" "$M/merchant/$u")
  link=$(grep -c 'layout-v2.css' /tmp/p.html 2>/dev/null); pv=$(grep -c 'pv2' /tmp/p.html 2>/dev/null)
  if [ "$code" != "200" ]; then fail=$((fail+1)); fail_list="$fail_list $u($code)"
  elif [ "$link" -eq 0 ]; then nolink=$((nolink+1)); fail_list="$fail_list $u(无link)"
  elif [ "$pv" -eq 0 ]; then nopv=$((nopv+1))
  else ok=$((ok+1)); fi
done
echo "商户: 200+link+pv2=$ok  缺link=$nolink  200但无pv2(自包含页)=$nopv  非200=$fail"
echo "异常页:$fail_list"

echo "=============== SaaS 后台（{len(a)} 条真实路由） ==============="
ck2=/tmp/ck_a; rm -f $ck2
curl -s -c $ck2 -o /dev/null -X POST -H "$AH" -d "username=saas_admin&password=admin123" "$A/admin/login"
A_PAGES="{' '.join(a)}"
ok2=0; nolink2=0; nopv2=0; fail2=0; fail_list2=""
for u in $A_PAGES; do
  code=$(curl -s -b $ck2 -H "$AH" -o /tmp/p2.html -w "%{{http_code}}" "$A/admin/$u")
  link=$(grep -c 'layout-v2.css' /tmp/p2.html 2>/dev/null); pv=$(grep -c 'pv2' /tmp/p2.html 2>/dev/null)
  if [ "$code" != "200" ]; then fail2=$((fail2+1)); fail_list2="$fail_list2 $u($code)"
  elif [ "$link" -eq 0 ]; then nolink2=$((nolink2+1)); fail_list2="$fail_list2 $u(无link)"
  elif [ "$pv" -eq 0 ]; then nopv2=$((nopv2+1))
  else ok2=$((ok2+1)); fi
done
echo "SaaS: 200+link+pv2=$ok2  缺link=$nolink2  200但无pv2=$nopv2  非200=$fail2"
echo "异常页:$fail_list2"
"""

open("_tools/verify_deployed_l2.sh", "w", encoding="utf-8", newline="\n").write(script)
print("routes: merchant", len(m), "admin", len(a))
