#!/bin/bash
# GEO 体检诊断 + 巡检闸门 验证脚本（在 127.0.0.1:8090 上执行）
B=http://127.0.0.1:8090
J=/tmp/geo_cj3.txt
rm -f $J
curl -s -c $J -X POST -d "username=admin&password=admin123" $B/merchant/login -o /dev/null

echo "===== 1. 页面 HTTP 码 ====="
for p in geo geo-diagnose geo-questions geo-sources geo-knowledge geo-inspect geo-leads monitor; do
  code=$(curl -s -o /dev/null -w "%{http_code}" -b $J "$B/merchant/ai/$p")
  echo "  /merchant/ai/$p = $code"
done

echo ""
echo "===== 2. 诊断接口（项目 5，真实结论）====="
curl -s -b $J "$B/merchant/api/geo/diagnose?projectId=5" | head -c 1200
echo ""

echo ""
echo "===== 3. 诊断接口异常入参 ====="
echo -n "  缺 projectId      : "; curl -s -b $J "$B/merchant/api/geo/diagnose" | head -c 160; echo ""
echo -n "  不存在的项目 99999: "; curl -s -b $J "$B/merchant/api/geo/diagnose?projectId=99999" | head -c 160; echo ""

echo ""
echo "===== 4. 问句闸门：建一个空问句项目再触发巡检 ====="
RES=$(curl -s -b $J -X POST -H "Content-Type: application/json" \
  -d '{"brandName":"闸门测试项目","storeId":1,"packageType":"A"}' $B/merchant/api/geo/projects)
echo "  建项目: $(echo $RES | head -c 200)"
PID=$(echo "$RES" | grep -o '"id":[0-9]*' | head -1 | grep -o '[0-9]*')
echo "  新项目 id = $PID"
if [ -n "$PID" ]; then
  echo -n "  触发巡检（期望被拒绝）: "
  curl -s -b $J -X POST -H "Content-Type: application/json" \
    -d "{\"projectId\":$PID,\"models\":[\"minimax\"],\"limit\":1}" $B/merchant/api/geo/inspect/run | head -c 300
  echo ""
  echo "  清理测试项目 id=$PID"
  mysql -ulenscabin_com -p${DB_PASSWORD:CHANGE_ME_SEE_SERVER} lenscabin_com -e "DELETE FROM lc_geo_project WHERE id=$PID;" 2>/dev/null
  echo "  剩余项目: $(mysql -N -ulenscabin_com -p${DB_PASSWORD:CHANGE_ME_SEE_SERVER} lenscabin_com -e 'SELECT COUNT(*) FROM lc_geo_project WHERE brand_name="闸门测试项目";' 2>/dev/null)"
fi

echo ""
echo "===== 5. 巡检批次状态（并发闸门前置检查）====="
mysql -ulenscabin_com -p${DB_PASSWORD:CHANGE_ME_SEE_SERVER} lenscabin_com -e "SELECT id,project_id,round_no,status,question_count FROM lc_geo_inspect_run WHERE project_id=5 ORDER BY id;" 2>/dev/null

echo ""
echo "===== 6. 余额（闸门依赖）====="
mysql -ulenscabin_com -p${DB_PASSWORD:CHANGE_ME_SEE_SERVER} lenscabin_com -e "SELECT store_id,balance,total_consumed,(total_recharged-total_consumed) should_be,(balance-(total_recharged-total_consumed)) diff FROM lc_store_quota_model WHERE store_id=1;" 2>/dev/null
