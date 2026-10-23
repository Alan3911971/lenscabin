#!/bin/bash
# pv2 版式升级部署后验证：逐页 HTTP 码 + pv2 挂载 + 关键样式资源
SSH_HINT=1
M=http://127.0.0.1:8090
A=http://127.0.0.1:8089

echo "==================== 1. 样式资源 ===================="
for u in "$M/static/merchant/layout-v2.css" "$A/static/admin/layout-v2.css" \
         "$M/static/merchant/theme.css" "$A/static/admin/theme.css"; do
  printf "%-52s %s\n" "$u" "$(curl -s -o /dev/null -w '%{http_code} %{size_download}B' "$u")"
done

echo "==================== 2. 商户后台逐页 ===================="
ck=/tmp/ck_v2; rm -f $ck
curl -s -c $ck -o /dev/null -X POST -d "username=admin&password=admin123" "$M/merchant/login"
M_PAGES="orders products coupons customers staff staff-list finance inventory inbounds outbounds
transfers stocktakes brands categories comments contents devices dict-config distribute fission
group-buy flash-sale guide-orders guide-report marketing/coupons marketing/dashboard marketing/first-order
marketing/flash-sales marketing/group-buys marketing/group-instances optical-packages payments
platform-accounts price-zones production purchases reconciliation refunds roles settlements
shipping-zones shop-templates sys-logs tryon-media tryon-sessions tryon-stats videos voice-calls
withdrawals stores store-config store-board merchant-dashboard monitor frames lenses
erp/customers erp/orders erp/materials erp/bom erp/finance erp/analytics erp/qc
erp/stagnant erp/stocktake erp/trace erp/wages erp/work-orders erp/outsource erp/kanban
ai/geo ai/geo-overview ai/automation ai/config ai/member ai/monitor ai/pipeline ai/workbench
ai/launch ai/distribute ai/draft-review ai/draft-todo ai/chat ai/geo-inspect ai/geo-knowledge
ai/geo-leads ai/geo-questions ai/geo-sources ai/geo-diagnose"
ok=0; fail=0; nopv=0
for u in $M_PAGES; do
  code=$(curl -s -b $ck -o /tmp/pv.html -w "%{http_code}" "$M/merchant/$u")
  pv=$(grep -c 'pv2' /tmp/pv.html 2>/dev/null || echo 0)
  if [ "$code" = "200" ]; then
    if [ "$pv" -gt 0 ]; then ok=$((ok+1)); else nopv=$((nopv+1)); printf "  [200 无pv2] %-26s\n" "$u"; fi
  else
    fail=$((fail+1)); printf "  [%-3s] %-26s\n" "$code" "$u"
  fi
done
echo "商户: 200+pv2=$ok  200无pv2=$nopv  非200=$fail"

echo "==================== 3. SaaS 后台逐页 ===================="
ck2=/tmp/ck_v2a; rm -f $ck2
curl -s -c $ck2 -o /dev/null -X POST -d "username=admin&password=admin123" "$A/admin/login"
A_PAGES="dashboard orders products categories sites users reviews balance call-logs saas-config
saas-dashboard saas-factories saas-logs quota-model quota-tryon quota-purchases quota-recharge
quota-report quota-consumption store-quota store/customer-list store/customer-detail store/orders/list
store/products/list store/inventory/list store/members/list store/staff-list store/coupons/list
store/coupon/list store/finance/overview store/finance/settlements store/finance/withdrawals
store/purchase/list store/pos/orders store/prescription/list store/refund-list store/report
store/report-dashboard store/settlement store/staff-list store/suppliers store/tryon-dashboard
store/tryon-records store/tryon-device-list store/notify-list store/logs store/handover
store/shift-list store/repair-list store/return-order-list store/pickup-list store/decoration-home
store/shop-design/brand store/shop-design/images store/shop-design/templates store/agent-tasks
store/followup-list store/appointment-list store/group-manage/list store/group-buy/list
store/group-buy/form store/flash-sale/list store/fission/list store/fission/rewards
store/blind-box/list store/blind-box/prizes store/blind-box/records store/content/list
store/content/videos store/guide/list store/guide-report/dashboard store/guide-order/list
store/inventory/alerts store/inventory/transfer store/inventory/stocktake store/inventory/purchase
store/lenses/list store/frames/list store/fulfillment/delivery store/fulfillment/pending
store/fulfillment/processing store/fulfillment/ship store/wechat-config store/customer-service
store/online-shop store/promotion-list store/refund-detail store/refund-reviewers
store/purchase-record store/shipping/list store/shipping/form store/members/form"
ok2=0; fail2=0; nopv2=0
for u in $A_PAGES; do
  code=$(curl -s -b $ck2 -o /tmp/pv2.html -w "%{http_code}" "$A/admin/$u")
  pv=$(grep -c 'pv2' /tmp/pv2.html 2>/dev/null || echo 0)
  if [ "$code" = "200" ]; then
    if [ "$pv" -gt 0 ]; then ok2=$((ok2+1)); else nopv2=$((nopv2+1)); printf "  [200 无pv2] %-26s\n" "$u"; fi
  else
    fail2=$((fail2+1)); printf "  [%-3s] %-26s\n" "$code" "$u"
  fi
done
echo "SaaS: 200+pv2=$ok2  200无pv2=$nopv2  非200=$fail2"

echo "==================== 4. 服务与日志 ===================="
systemctl is-active lenscabin-merchant lenscabin-admin
echo -n "merchant 近 300 行 ERROR: "; tail -300 /opt/lenscabin/logs/lenscabin-merchant/spring.log 2>/dev/null | grep -ciE " ERROR " || echo 0
echo -n "admin 近 300 行 ERROR: ";    tail -300 /opt/lenscabin/logs/admin.log 2>/dev/null | grep -ciE " ERROR " || echo 0
