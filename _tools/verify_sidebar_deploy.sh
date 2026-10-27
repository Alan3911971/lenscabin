#!/bin/bash
# 侧边栏标准化 · 部署后验证（在服务器本机跑，127.0.0.1 直连绕过外网）
M=http://127.0.0.1:8090
A=http://127.0.0.1:8089
AH='Host: saas.lenscabin.com'

echo "===== 1. CSS 是否为本次发布的版本 ====="
echo -n "admin.css     "; curl -s -H "$AH" "$A/static/admin/admin.css" | sha256sum | awk '{print $1}'
echo -n "merchant.css  "; curl -s "$M/static/merchant/merchant.css" | sha256sum | awk '{print $1}'
echo -n "theme.css(a)  "; curl -s "$A/static/admin/theme.css" | sha256sum | awk '{print $1}'
echo -n "theme.css(m)  "; curl -s "$M/static/merchant/theme.css" | sha256sum | awk '{print $1}'

echo ""
echo "===== 2. 侧栏关键规则是否落到线上 CSS ====="
AC=$(curl -s -H "$AH" "$A/static/admin/admin.css")
MC=$(curl -s "$M/static/merchant/merchant.css")
chk() { if echo "$2" | grep -q -- "$3"; then echo "  OK   $1"; else echo "  MISS $1  ($3)"; fi; }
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
c1=$(curl -s -c $ck -o /dev/null -w '%{http_code}' -X POST -d "username=admin&password=admin123" "$M/merchant/login")
ck2=/tmp/ck_sa; rm -f $ck2
c2=$(curl -s -c $ck2 -H "$AH" -o /dev/null -w '%{http_code}' -X POST -d "username=saas_admin&password=admin123" "$A/admin/login")
echo "  merchant login=$c1   saas login=$c2"
curl -sL -b $ck -o /tmp/land.html -w "  merchant 落地: %{http_code} %{url_effective}\n" "$M/merchant/board/fullscreen"
curl -sL -b $ck2 -H "$AH" -o /tmp/land2.html -w "  saas 落地: %{http_code} %{url_effective}\n" "$A/admin/dashboard"

echo ""
echo "===== 4. 商家后台页面（109 条） ====="
ok=0; fail=0; nosb=0; bad=""
for u in agent-workbench ai/brand/onboarding ai/geo ai/geo-diagnose ai/geo-inspect ai/geo-knowledge ai/geo-leads ai/geo-questions ai/geo-sources ai/pipeline board/fullscreen brands categories charges comments dashboard decorations devices dict-config dict-config/list erp/agent erp/agent/price-suggest erp/analytics erp/bom erp/customers erp/finance erp/inv-ops erp/kanban erp/materials erp/materials/tx erp/orders erp/outsource erp/qc erp/stagnant erp/stocktake erp/trace erp/wages erp/work-orders erp/work-orders/create face-recommends finance fission-orders flash-sale-orders frames/create group-buy group-buy-orders guide-orders guide-orders/search-frames guide-orders/search-lenses guide-orders/search-member guide-orders/tryon-unassigned-count guide-report guide-settlements inventory inventory/inbounds inventory/inbounds/create inventory/logs inventory/outbounds inventory/outbounds/create inventory/overview inventory/stocktakes inventory/stocktakes/create inventory/transfers inventory/transfers/create lenses/create marketing marketing/coupon-records marketing/coupons marketing/flash-sales marketing/group-buys marketing/group-instances media monitor multi-discounts optical-packages orders payments platform-accounts price-zones processing production products products/create products/search-json profit-settlements purchases purchases-old quota/store-pricing quota/store-purchases recharge reconciliation refunds roles settlements shop-templates staff/create store-config store-purchase-outbound-new store-purchase-payments-new store-purchases-new stores sys-logs tryon-media tryon-sessions tryon-stats warehouse/outbound warehouse/outbound/create withdrawals wx-binding; do
  code=$(curl -sL -b $ck -o /tmp/p.html -w "%{http_code}" "$M/merchant/$u")
  sb=$(grep -c 'admin-sidebar' /tmp/p.html 2>/dev/null)
  if [ "$code" != "200" ]; then fail=$((fail+1)); bad="$bad $u($code)"
  elif [ "$sb" -eq 0 ]; then nosb=$((nosb+1)); bad="$bad $u(无侧栏)"
  else ok=$((ok+1)); fi
done
echo "  200+有侧栏=$ok   无侧栏=$nosb   非200=$fail"
echo "  异常:$bad"

echo ""
echo "===== 5. SaaS 后台页面（73 条） ====="
ok2=0; fail2=0; nosb2=0; bad2=""
for u in billing/invoices dashboard dashboard/today products/add publish/content purchase-records quota/model quota/purchases quota/recharge quota/report quota/tryon saas/config saas/factories saas/logs sites store/content/create store/customer/shop store/finance/dividend store/finance/guide-commission store/finance/overview store/finance/statement store/finance/withdraw store/fission/create store/flash-sale/add store/frames store/frames/create store/group-buy/add store/guide-order/ai-chat store/guide-order/create store/guide-report/tryon-stats store/guide/add store/market/face-recommend store/market/package store/market/price-zone store/mavis/aftersale store/mavis/content store/mavis/data store/mavis/frontend store/mavis/marketing store/mavis/product store/mavis/video store/members/create store/notify/templates store/pickup/overdue store/pos/create store/prescription/create store/production store/promotion/coupons/create store/promotion/create store/purchase/create store/quota/purchase store/refunds/reviewers store/report/dashboard store/service/followup store/service/notify store/service/refund store/service/repair store/service/shift store/shipping/add store/shop-design/brand store/shop-design/images store/shop-design/templates store/staff/create store/staff/password store/stores store/tryon/dashboard store/tryon/records users volc-accounts volc-accounts/create volc-accounts/providers wechat-pay wechat-pay/create; do
  code=$(curl -sL -b $ck2 -H "$AH" -o /tmp/p2.html -w "%{http_code}" "$A/admin/$u")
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
