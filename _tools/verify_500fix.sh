#!/bin/bash
# 2026-10-23 500 修复专项验收：逐个打此前挂掉的页面 + 潜伏页 + 编辑分支
M=http://127.0.0.1:8090
A=http://127.0.0.1:8089
AH='Host: saas.lenscabin.com'

echo "=============== 专项1：此前的 500 页 ==============="
ck=/tmp/ck_f; rm -f $ck
curl -s -c $ck -o /dev/null -X POST -d "username=admin&password=admin123" "$M/merchant/login"
for u in quota/store-pricing quota/store-purchases guide-orders/search-member; do
  code=$(curl -s -m 15 -b $ck -o /tmp/p.html -w "%{http_code}" "$M/merchant/$u")
  echo "商户 /$u -> $code"
done

ck2=/tmp/ck_fa; rm -f $ck2
curl -s -c $ck2 -o /dev/null -X POST -H "$AH" -d "username=saas_admin&password=admin123" "$A/admin/login"
for u in products/add quota/model store/content/create store/frames/create store/promotion/create store/tryon/dashboard store/quota/purchase billing/invoices publish/content saas store/decoration; do
  code=$(curl -s -m 15 -b $ck2 -H "$AH" -o /tmp/p2.html -w "%{http_code}" "$A/admin/$u")
  echo "SaaS /$u -> $code"
done

echo "=============== 专项2：编辑分支（从列表页抠真实 id） ==============="
# 内容编辑页
cid=$(curl -s -m 15 -b $ck2 -H "$AH" "$A/admin/store/content" | grep -o '/admin/store/content/edit/[0-9]*' | head -1 | grep -o '[0-9]*$')
if [ -n "$cid" ]; then
  code=$(curl -s -m 15 -b $ck2 -H "$AH" -o /tmp/e1.html -w "%{http_code}" "$A/admin/store/content/edit/$cid")
  act=$(grep -o '<form action="[^"]*"' /tmp/e1.html | head -1)
  echo "内容编辑页 id=$cid -> $code  $act"
else
  echo "内容编辑页：列表无数据，跳过（创建页已验）"
fi
# 活动编辑页
pid=$(curl -s -m 15 -b $ck2 -H "$AH" "$A/admin/store/promotion" | grep -o '/admin/store/promotion/edit/[0-9]*' | head -1 | grep -o '[0-9]*$')
if [ -n "$pid" ]; then
  code=$(curl -s -m 15 -b $ck2 -H "$AH" -o /tmp/e2.html -w "%{http_code}" "$A/admin/store/promotion/edit/$pid")
  act=$(grep -o '<form action="[^"]*"' /tmp/e2.html | head -1)
  echo "活动编辑页 id=$pid -> $code  $act"
else
  echo "活动编辑页：列表无数据，跳过（创建页已验）"
fi
# 镜架编辑页
fid=$(curl -s -m 15 -b $ck2 -H "$AH" "$A/admin/store/frames" | grep -o '/admin/store/frames/edit/[0-9]*' | head -1 | grep -o '[0-9]*$')
if [ -n "$fid" ]; then
  code=$(curl -s -m 15 -b $ck2 -H "$AH" -o /tmp/e3.html -w "%{http_code}" "$A/admin/store/frames/edit/$fid")
  echo "镜架编辑页 id=$fid -> $code"
else
  echo "镜架编辑页：列表无数据，跳过"
fi
# 商品编辑页（SaaS product-form）
pid2=$(curl -s -m 15 -b $ck2 -H "$AH" "$A/admin/products" | grep -o '/admin/products/edit/[0-9]*' | head -1 | grep -o '[0-9]*$')
if [ -n "$pid2" ]; then
  code=$(curl -s -m 15 -b $ck2 -H "$AH" -o /tmp/e4.html -w "%{http_code}" "$A/admin/products/edit/$pid2")
  echo "商品编辑页 id=$pid2 -> $code"
else
  echo "商品编辑页：列表无数据，跳过"
fi

echo "=============== 专项3：新错误复查（部署后 60 秒内日志） ==============="
tail -300 /opt/lenscabin/logs/lenscabin-merchant/spring.log | grep -c 'THYMELEAF.*Exception' | sed 's/^/商户模板异常条数: /'
tail -300 /opt/lenscabin/logs/admin.log | grep -c 'THYMELEAF.*Exception' | sed 's/^/SaaS模板异常条数: /'
