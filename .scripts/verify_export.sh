#!/bin/bash
set -e
CJ=/tmp/lc_cookies4.txt
rm -f "$CJ"
curl -s -c "$CJ" -o /dev/null -d "username=admin&password=admin123" http://127.0.0.1:8090/merchant/login
echo "=== flash export ==="
curl -s -b "$CJ" "http://127.0.0.1:8090/merchant/marketing/flash-sales/export" -o /tmp/exp_flash.csv -D /tmp/exp_flash.hdr
head -c 120 /tmp/exp_flash.hdr | tr -d '\r'
echo "--- content ---"
cat /tmp/exp_flash.csv
echo "=== group export ==="
curl -s -b "$CJ" "http://127.0.0.1:8090/merchant/marketing/group-buys/export" -o /tmp/exp_group.csv
cat /tmp/exp_group.csv
echo "=== coupon export (filter status=DRAFT) ==="
curl -s -b "$CJ" "http://127.0.0.1:8090/merchant/marketing/coupons/export?status=DRAFT" -o /tmp/exp_cpn.csv
cat /tmp/exp_cpn.csv
echo "=== BOM check (first 3 bytes) ==="
for f in /tmp/exp_flash.csv /tmp/exp_group.csv /tmp/exp_cpn.csv; do
  printf "%s: " "$f"
  head -c 3 "$f" | xxd -p
done
