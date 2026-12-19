#!/bin/bash
# GEO 模块完整测试：阶段1 页面路由 / 阶段2 只读 API（2026-10-13）
CJ=/tmp/geo_test_cj.txt
B=http://127.0.0.1:8090
rm -f $CJ
echo "===== 登录 ====="
code=$(curl -s -c $CJ -o /dev/null -w '%{http_code}' -d "username=admin&password=admin123" $B/merchant/login)
echo "login_http=$code  cookie_bytes=$(wc -c < $CJ 2>/dev/null)"

echo ""
echo "===== 阶段1：8 个页面路由 ====="
for u in /merchant/ai/geo /merchant/ai/geo-diagnose /merchant/ai/geo-questions /merchant/ai/geo-sources \
         /merchant/ai/geo-knowledge /merchant/ai/geo-inspect /merchant/ai/geo-leads /merchant/ai/monitor; do
  body=$(curl -s -b $CJ -o /tmp/_p.html -w '%{http_code}' "$B$u")
  sz=$(wc -c < /tmp/_p.html)
  err=$(grep -c -i "Exception\|Whitelabel\|Internal Server Error" /tmp/_p.html 2>/dev/null)
  echo "$u -> http=$body bytes=$sz errflag=$err"
done

echo ""
echo "===== 阶段2：只读 REST API（projectId=5）====="
api() {
  local name=$1; local url=$2
  local out=$(curl -s -b $CJ -m 30 "$B$url")
  local n=$(printf '%s' "$out" | wc -c)
  local ok=$(printf '%s' "$out" | grep -c '"success":true')
  local msg=$(printf '%s' "$out" | head -c 260)
  echo "[$name] bytes=$n success=$ok"
  echo "    $msg"
}
api overview      "/merchant/api/geo/overview?projectId=5"
api monitor       "/merchant/api/geo/monitor?projectId=5"
api projects      "/merchant/api/geo/projects"
api questions     "/merchant/api/geo/questions?projectId=5"
api competitors   "/merchant/api/geo/competitors?projectId=5"
api sources       "/merchant/api/geo/sources"
api knowledge     "/merchant/api/geo/knowledge?projectId=5"
api runs          "/merchant/api/geo/inspect/runs?projectId=5"
api results       "/merchant/api/geo/inspect/results?runId=6"
api issues        "/merchant/api/geo/issues?projectId=5"
api leads         "/merchant/api/geo/leads?projectId=5"

echo ""
echo "===== 阶段2b：异常入参（应报错而非 500）====="
api questions_noPid "/merchant/api/geo/questions"
api results_badId   "/merchant/api/geo/inspect/results?runId=999999"
api overview_badPid "/merchant/api/geo/overview?projectId=999999"

echo ""
echo "TEST_PAGES_API_DONE"
