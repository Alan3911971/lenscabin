#!/bin/bash
M=http://127.0.0.1:8090
A=http://127.0.0.1:8089
AH='Host: saas.lenscabin.com'

echo "=============== 商户后台（109 条真实路由） ==============="
ck=/tmp/ck_m; rm -f $ck
curl -s -c $ck -o /dev/null -X POST -d "username=admin&password=admin123" "$M/merchant/login"
M_PAGES="agent-workbench ai/brand/onboarding ai/geo ai/geo-diagnose ai/geo-inspect ai/geo-knowledge ai/geo-leads ai/geo-questions ai/geo-sources ai/pipeline board/fullscreen brands categories charges comments dashboard decorations devices dict-config dict-config/list erp/agent erp/agent/price-suggest erp/analytics erp/bom erp/customers erp/finance erp/inv-ops erp/kanban erp/materials erp/materials/tx erp/orders erp/outsource erp/qc erp/stagnant erp/stocktake erp/trace erp/wages erp/work-orders erp/work-orders/create face-recommends finance fission-orders flash-sale-orders frames/create group-buy group-buy-orders guide-orders guide-orders/search-frames guide-orders/search-lenses guide-orders/search-member guide-orders/tryon-unassigned-count guide-report guide-settlements inventory inventory/inbounds inventory/inbounds/create inventory/logs inventory/outbounds inventory/outbounds/create inventory/overview inventory/stocktakes inventory/stocktakes/create inventory/transfers inventory/transfers/create lenses/create marketing marketing/coupon-records marketing/coupons marketing/flash-sales marketing/group-buys marketing/group-instances media monitor multi-discounts optical-packages orders payments platform-accounts price-zones processing production products products/create products/search-json profit-settlements purchases purchases-old quota/store-pricing quota/store-purchases recharge reconciliation refunds roles settlements shop-templates staff/create store-config store-purchase-outbound-new store-purchase-payments-new store-purchases-new stores sys-logs tryon-media tryon-sessions tryon-stats warehouse/outbound warehouse/outbound/create withdrawals wx-binding"
ok=0; nolink=0; nopv=0; fail=0; fail_list=""
for u in $M_PAGES; do
  code=$(curl -s -b $ck -o /tmp/p.html -w "%{http_code}" "$M/merchant/$u")
  link=$(grep -c 'layout-v2.css' /tmp/p.html 2>/dev/null); pv=$(grep -c 'pv2' /tmp/p.html 2>/dev/null)
  if [ "$code" != "200" ]; then fail=$((fail+1)); fail_list="$fail_list $u($code)"
  elif [ "$link" -eq 0 ]; then nolink=$((nolink+1)); fail_list="$fail_list $u(无link)"
  elif [ "$pv" -eq 0 ]; then nopv=$((nopv+1))
  else ok=$((ok+1)); fi
done
echo "商户: 200+link+pv2=$ok  缺link=$nolink  200但无pv2(自包含页)=$nopv  非200=$fail"
echo "异常页:$fail_list"

echo "=============== SaaS 后台（73 条真实路由） ==============="
ck2=/tmp/ck_a; rm -f $ck2
curl -s -c $ck2 -o /dev/null -X POST -H "$AH" -d "username=saas_admin&password=admin123" "$A/admin/login"
A_PAGES="billing/invoices saas dashboard dashboard/today products/add publish/content purchase-records quota/model quota/purchases quota/recharge quota/report quota/tryon saas/config saas/factories saas/logs sites store/content/create store/customer/shop store/finance/dividend store/finance/guide-commission store/finance/overview store/finance/statement store/finance/withdraw store/fission/create store/flash-sale/add store/frames store/frames/create store/group-buy/add store/guide-order/ai-chat store/guide-order/create store/guide-report/tryon-stats store/guide/add store/market/face-recommend store/market/package store/market/price-zone store/mavis/aftersale store/mavis/content store/mavis/data store/mavis/frontend store/mavis/marketing store/mavis/product store/mavis/video store/members/create store/notify/templates store/pickup/overdue store/pos/create store/prescription/create store/production store/promotion/coupons/create store/promotion/create store/purchase/create store/quota/purchase store/refunds/reviewers store/report/dashboard store/service/followup store/service/notify store/service/refund store/service/repair store/service/shift store/shipping/add store/shop-design/brand store/shop-design/images store/shop-design/templates store/staff/create store/staff/password store/decoration store/tryon/dashboard store/tryon/records users volc-accounts volc-accounts/create volc-accounts/providers wechat-pay wechat-pay/create"
ok2=0; nolink2=0; nopv2=0; fail2=0; fail_list2=""
for u in $A_PAGES; do
  code=$(curl -s -b $ck2 -H "$AH" -o /tmp/p2.html -w "%{http_code}" "$A/admin/$u")
  link=$(grep -c 'layout-v2.css' /tmp/p2.html 2>/dev/null); pv=$(grep -c 'pv2' /tmp/p2.html 2>/dev/null)
  if [ "$code" != "200" ]; then fail2=$((fail2+1)); fail_list2="$fail_list2 $u($code)"
  elif [ "$link" -eq 0 ]; then nolink2=$((nolink2+1)); fail_list2="$fail_list2 $u(无link)"
  elif [ "$pv" -eq 0 ]; then nopv2=$((nopv2+1))
  else ok2=$((ok2+1)); fi
done
echo "SaaS: 200+link+pv2=$ok2  缺link=$nolink2  200但无pv2=$nopv2  非200=$fail2"
echo "异常页:$fail_list2"
