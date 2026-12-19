#!/bin/bash
set -e
CJ=/tmp/lc_cookies.txt
rm -f "$CJ"
# 1. login
code=$(curl -s -c "$CJ" -o /tmp/lc_login_out.html -w '%{http_code}' \
  -d "username=admin&password=admin123" http://127.0.0.1:8090/merchant/login)
echo "login POST: $code"
# 2. follow redirect to check landing
landing=$(curl -s -b "$CJ" -L -o /dev/null -w '%{url_effective} %{http_code}' http://127.0.0.1:8090/merchant/login)
echo "landing: $landing"
# 3. dashboard page
curl -s -b "$CJ" http://127.0.0.1:8090/merchant/marketing -o /tmp/dash.html
echo "dash bytes: $(wc -c < /tmp/dash.html)"
echo "--- dashboard markers ---"
grep -oE '营销概览|秒杀活动|拼团活动|进行中拼团|优惠券|flashTotal|秒杀已售|拼团成团' /tmp/dash.html | sort | uniq -c
# 4. delete endpoint smoke (list page reachable + form exists)
curl -s -b "$CJ" http://127.0.0.1:8090/merchant/marketing/flash-sales -o /tmp/flash.html
echo "--- flash delete form ---"
grep -c 'flash-sales/delete' /tmp/flash.html
curl -s -b "$CJ" http://127.0.0.1:8090/merchant/marketing/group-buys -o /tmp/group.html
echo "--- group delete form ---"
grep -c 'group-buys/delete' /tmp/group.html
