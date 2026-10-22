#!/bin/bash
# GEO 写接口闭环测试（建→改→删，规矩51④自带清理）+ 巡检触发的边界校验
CJ=/tmp/geo_test_cj.txt
B=http://127.0.0.1:8090
M="mysql -ulenscabin_com -p${DB_PASSWORD:CHANGE_ME_SEE_SERVER} lenscabin_com"
CODE="GEOTEST$(date +%H%M%S)"

echo "===== 1. 创建项目 ====="
R=$(curl -s -b $CJ -X POST -H 'Content-Type: application/json' \
  -d "{\"projectCode\":\"$CODE\",\"storeId\":1,\"brandName\":\"测试品牌\",\"industry\":\"眼镜零售\",\"serviceArea\":\"南京\",\"packageType\":\"A\"}" \
  $B/merchant/api/geo/projects)
echo "$R"
PID=$(echo "$R" | grep -o '"id":[0-9]*' | head -1 | grep -o '[0-9]*')
echo "PID=$PID"

if [ -z "$PID" ]; then echo "!! 建项目失败，中止"; exit 1; fi

echo ""
echo "===== 2. 批量加问句 ====="
curl -s -b $CJ -X POST -H 'Content-Type: application/json' \
  -d "{\"projectId\":$PID,\"questions\":[\"测试问句A\",\"测试问句B\"],\"category\":\"SELECTION\",\"priority\":\"P1\"}" \
  $B/merchant/api/geo/questions | head -c 300
echo ""
echo "--- 回读 ---"
curl -s -b $CJ "$B/merchant/api/geo/questions?projectId=$PID" | head -c 400
echo ""

echo ""
echo "===== 3. 加竞品 / 信源 / 知识库 ====="
echo -n "competitors: "; curl -s -b $CJ -X POST -H 'Content-Type: application/json' \
  -d "{\"projectId\":$PID,\"names\":[\"竞品X\",\"竞品Y\"]}" $B/merchant/api/geo/competitors | head -c 200
echo ""
echo -n "source add: "; curl -s -b $CJ -X POST -H 'Content-Type: application/json' \
  -d "{\"platformName\":\"测试信源\",\"sourceType\":\"MEDIA\",\"weight\":60,\"fitContentType\":\"测试\",\"publishMode\":\"MANUAL\"}" \
  $B/merchant/api/geo/sources | head -c 200
echo ""
echo -n "knowledge: "; curl -s -b $CJ -X POST -H 'Content-Type: application/json' \
  -d "{\"projectId\":$PID,\"moduleCode\":\"BASE\",\"title\":\"测试知识条目\",\"content\":\"{}\"}" \
  $B/merchant/api/geo/knowledge | head -c 200
echo ""
echo -n "knowledge list: "; curl -s -b $CJ "$B/merchant/api/geo/knowledge?projectId=$PID" | head -c 200
echo ""

echo ""
echo "===== 4. 巡检触发的边界校验（不真跑，避免额外扣费）====="
echo -n "空项目触发（应提示无问句/无问句可跑）: "
# 新建一个空项目用于触发校验
R2=$(curl -s -b $CJ -X POST -H 'Content-Type: application/json' \
  -d "{\"projectCode\":\"${CODE}EMPTY\",\"storeId\":1,\"brandName\":\"空项目\",\"industry\":\"测试\",\"serviceArea\":\"南京\",\"packageType\":\"A\"}" \
  $B/merchant/api/geo/projects)
PID2=$(echo "$R2" | grep -o '"id":[0-9]*' | head -1 | grep -o '[0-9]*')
curl -s -b $CJ -X POST -H 'Content-Type: application/json' -d "{\"projectId\":$PID2}" \
  $B/merchant/api/geo/inspect/run | head -c 250
echo ""
echo -n "越权项目触发（projectId=999999，应拒绝）: "
curl -s -b $CJ -X POST -H 'Content-Type: application/json' -d '{"projectId":999999}' \
  $B/merchant/api/geo/inspect/run | head -c 250
echo ""

echo ""
echo "===== 5. 删除问句 ====="
QID=$($M -N -e "SELECT id FROM lc_geo_question WHERE project_id=$PID LIMIT 1" 2>/dev/null)
echo -n "delete question $QID: "
curl -s -b $CJ -X POST "$B/merchant/api/geo/questions/$QID/delete" | head -c 150
echo ""

echo ""
echo "===== 6. 清理测试数据 ====="
$M -e "DELETE FROM lc_geo_question WHERE project_id IN ($PID,$PID2); DELETE FROM lc_geo_competitor WHERE project_id=$PID; DELETE FROM lc_geo_knowledge WHERE project_id=$PID; DELETE FROM lc_geo_source WHERE platform_name='测试信源'; DELETE FROM lc_geo_project WHERE id IN ($PID,$PID2);" 2>/dev/null
echo "剩余测试项目数: $($M -N -e 'SELECT COUNT(*) FROM lc_geo_project' 2>/dev/null)"
echo "剩余信源数: $($M -N -e 'SELECT COUNT(*) FROM lc_geo_source WHERE deleted=0' 2>/dev/null)"
echo ""
echo "TEST_WRITE_API_DONE"
