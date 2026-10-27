# -*- coding: utf-8 -*-
"""生成侧边栏标准化部署后的验证脚本（HTTP 全量 + CSS 版本 + 侧栏标记）"""
import json

d = json.load(open("_build_v2/_routes.json", encoding="utf-8"))


def clean(ps):
    out = []
    for p in ps:
        if any(k in p for k in ("api/", ".css", ".js", "export", "login", "logout", "unread-count")):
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
# 侧边栏标准化 · 部署后验证（在服务器本机跑，127.0.0.1 直连绕过外网）
M=http://127.0.0.1:8090
A=http://127.0.0.1:8089
AH='Host: saas.lenscabin.com'

echo "===== 1. CSS 是否为本次发布的版本 ====="
echo -n "admin.css     "; curl -s -H "$AH" "$A/static/admin/admin.css" | sha256sum | awk '{{print $1}}'
echo -n "merchant.css  "; curl -s "$M/static/merchant/merchant.css" | sha256sum | awk '{{print $1}}'
echo -n "theme.css(a)  "; curl -s "$A/static/admin/theme.css" | sha256sum | awk '{{print $1}}'
echo -n "theme.css(m)  "; curl -s "$M/static/merchant/theme.css" | sha256sum | awk '{{print $1}}'

echo ""
echo "===== 2. 侧栏关键规则是否落到线上 CSS ====="
AC=$(curl -s -H "$AH" "$A/static/admin/admin.css")
MC=$(curl -s "$M/static/merchant/merchant.css")
chk() {{ if echo "$2" | grep -q -- "$3"; then echo "  OK   $1"; else echo "  MISS $1  ($3)"; fi; }}
chk "admin 滚动条槽恒占位"   "$AC" "scrollbar-gutter:stable"
chk "admin 徽章锁高 17px"    "$AC" "height:17px"
chk "admin 行内不换行 group" "$AC" "row-gap:0"
chk "admin Firefox 兜底"     "$AC" "supports not selector(::-webkit-scrollbar)"
chk "merchant 收起藏子菜单"  "$MC" ".admin-sidebar.collapsed .menu-group.open > .menu-sub"
chk "merchant 收起只留图标"  "$MC" "font-size:0"
chk "merchant 收起折叠按钮"  "$MC" ".admin-sidebar.collapsed .brand .btn-icon"

echo ""
echo "===== 3. 登录 ====="
ck=/tmp/ck_sm; rm -f $ck
c1=$(curl -s -c $ck -o /dev/null -w '%{{http_code}}' -X POST -d "username=admin&password=admin123" "$M/merchant/login")
ck2=/tmp/ck_sa; rm -f $ck2
c2=$(curl -s -c $ck2 -H "$AH" -o /dev/null -w '%{{http_code}}' -X POST -d "username=saas_admin&password=admin123" "$A/admin/login")
echo "  merchant login=$c1   saas login=$c2"
curl -sL -b $ck -o /tmp/land.html -w "  merchant 落地: %{{http_code}} %{{url_effective}}\\n" "$M/merchant/board/fullscreen"
curl -sL -b $ck2 -H "$AH" -o /tmp/land2.html -w "  saas 落地: %{{http_code}} %{{url_effective}}\\n" "$A/admin/dashboard"

echo ""
echo "===== 4. 商家后台页面（{len(m)} 条） ====="
ok=0; fail=0; nosb=0; bad=""
for u in {' '.join(m)}; do
  code=$(curl -sL -b $ck -o /tmp/p.html -w "%{{http_code}}" "$M/merchant/$u")
  sb=$(grep -c 'admin-sidebar' /tmp/p.html 2>/dev/null)
  if [ "$code" != "200" ]; then fail=$((fail+1)); bad="$bad $u($code)"
  elif [ "$sb" -eq 0 ]; then nosb=$((nosb+1)); bad="$bad $u(无侧栏)"
  else ok=$((ok+1)); fi
done
echo "  200+有侧栏=$ok   无侧栏=$nosb   非200=$fail"
echo "  异常:$bad"

echo ""
echo "===== 5. SaaS 后台页面（{len(a)} 条） ====="
ok2=0; fail2=0; nosb2=0; bad2=""
for u in {' '.join(a)}; do
  code=$(curl -sL -b $ck2 -H "$AH" -o /tmp/p2.html -w "%{{http_code}}" "$A/admin/$u")
  sb=$(grep -c 'admin-sidebar' /tmp/p2.html 2>/dev/null)
  if [ "$code" != "200" ]; then fail2=$((fail2+1)); bad2="$bad2 $u($code)"
  elif [ "$sb" -eq 0 ]; then nosb2=$((nosb2+1)); bad2="$bad2 $u(无侧栏)"
  else ok2=$((ok2+1)); fi
done
echo "  200+有侧栏=$ok2   无侧栏=$nosb2   非200=$fail2"
echo "  异常:$bad2"

echo ""
echo "===== 6. SaaS 侧栏是否已无 Bootstrap 空类名 ====="
curl -s -b $ck2 -H "$AH" "$A/admin/dashboard" > /tmp/dash.html
echo "  badge bg-success 残留: $(grep -c 'badge bg-success' /tmp/dash.html)"
echo "  badge badge-success  : $(grep -c 'badge badge-success' /tmp/dash.html)"

echo ""
echo "===== 7. 服务状态 ====="
systemctl is-active lenscabin-admin lenscabin-merchant
"""

open("_tools/verify_sidebar_deploy.sh", "w", encoding="utf-8", newline="\n").write(script)
print("routes: merchant", len(m), "admin", len(a))
