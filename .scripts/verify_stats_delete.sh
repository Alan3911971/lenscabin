#!/bin/bash
set -e
CJ=/tmp/lc_cookies2.txt
rm -f "$CJ"
curl -s -c "$CJ" -o /dev/null -d "username=admin&password=admin123" http://127.0.0.1:8090/merchant/login
# extract stat numbers from dashboard
curl -s -b "$CJ" http://127.0.0.1:8090/merchant/marketing -o /tmp/dash2.html
echo "=== dashboard stat cards (first values after markers) ==="
python3 - <<'PY'
import re
h = open('/tmp/dash2.html', encoding='utf-8').read()
for label in ['秒杀活动','秒杀已售','拼团活动','拼团成团','进行中拼团','优惠券']:
    i = h.find(label)
    seg = h[i:i+400]
    m = re.search(r'fs-4 fw-bold[^>]*>([^<]+)<', seg)
    print(label, '=>', m.group(1) if m else '?')
# GMV and sub-stats
for pat in ['GMV','累计订单','发放','核销']:
    for m in re.finditer(pat, h):
        seg = h[m.start():m.start()+200]
        v = re.search(r'[¥<]?\s*([0-9,]+(?:\.[0-9]+)?)\s*<', seg)
        if v: print(pat, '=>', v.group(1)); break
PY
echo "=== create throwaway flash sale ==="
newid=$(curl -s -b "$CJ" -o /dev/null -w '%{redirect_url}' \
  -d "productName=删除测试临时活动&seckillPrice=9.90&originalPrice=99&totalStock=10&seckillType=GOODS&channel=ALL&status=DRAFT" \
  http://127.0.0.1:8090/merchant/marketing/flash-sales/save)
echo "redirect: $newid"
# find the created id
ID=$(mysql -ulenscabin_com -p${DB_PASSWORD:CHANGE_ME_SEE_SERVER} lenscabin_com -N -e \
  "SELECT id FROM lc_flash_sale WHERE product_name='删除测试临时活动' ORDER BY id DESC LIMIT 1" 2>/dev/null)
echo "created id: $ID"
echo "=== delete it ==="
curl -s -b "$CJ" -o /dev/null -w 'delete POST: %{http_code}\n' \
  -X POST "http://127.0.0.1:8090/merchant/marketing/flash-sales/delete/$ID"
LEFT=$(mysql -ulenscabin_com -p${DB_PASSWORD:CHANGE_ME_SEE_SERVER} lenscabin_com -N -e \
  "SELECT COUNT(*) FROM lc_flash_sale WHERE id=$ID" 2>/dev/null)
echo "rows after delete: $LEFT"
