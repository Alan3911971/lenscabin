#!/bin/bash
set -e
CJ=/tmp/lc_cookies3.txt
rm -f "$CJ"
curl -s -c "$CJ" -o /dev/null -d "username=admin&password=admin123" http://127.0.0.1:8090/merchant/login
curl -s -b "$CJ" -o /dev/null -w 'create group: %{http_code}\n' \
  -d "productName=删除测试临时拼团&groupPrice=19.90&originalPrice=199&groupSize=2&groupType=NORMAL&channel=ALL&activityType=GOODS&status=DRAFT" \
  http://127.0.0.1:8090/merchant/marketing/group-buys/save
ID=$(mysql -ulenscabin_com -p${DB_PASSWORD:CHANGE_ME_SEE_SERVER} lenscabin_com -N -e \
  "SELECT id FROM lc_group_buy WHERE product_name='删除测试临时拼团' ORDER BY id DESC LIMIT 1" 2>/dev/null)
echo "created group id: $ID"
curl -s -b "$CJ" -o /dev/null -w 'delete group: %{http_code}\n' \
  -X POST "http://127.0.0.1:8090/merchant/marketing/group-buys/delete/$ID"
LEFT=$(mysql -ulenscabin_com -p${DB_PASSWORD:CHANGE_ME_SEE_SERVER} lenscabin_com -N -e \
  "SELECT COUNT(*) FROM lc_group_buy WHERE id=$ID" 2>/dev/null)
echo "rows after delete: $LEFT"
