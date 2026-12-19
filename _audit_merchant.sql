SELECT '=== 1. 双扣流水(近14天按日/来源) ===' AS h;
SELECT store_id, source, COUNT(*) AS cnt, DATE(created_at) AS d
FROM lc_quota_consumption
WHERE created_at >= NOW() - INTERVAL 14 DAY
GROUP BY store_id, source, DATE(created_at)
ORDER BY d DESC, store_id LIMIT 30;

SELECT '=== 2. 充值记录(StoreQuotaPurchase 最近10条) ===' AS h;
SELECT id, store_id, factory_id, quota_type, tryon_amount, total_amount, payment_status, payment_method, remark, created_at
FROM lc_store_quota_purchase ORDER BY id DESC LIMIT 10;

SELECT '=== 3. 订单双表统计 ===' AS h;
SELECT 'lc_order_total' AS k, COUNT(*) AS v FROM lc_order
UNION ALL SELECT 'lc_spectacle_order_total', COUNT(*) FROM lc_spectacle_order
UNION ALL SELECT 'lc_order_paid', COUNT(*) FROM lc_order WHERE status='PAID'
UNION ALL SELECT 'lc_spectacle_paid', COUNT(*) FROM lc_spectacle_order WHERE status='PAID'
UNION ALL SELECT 'lc_order_no_has_spectacle', COUNT(DISTINCT o.order_no) FROM lc_order o JOIN lc_spectacle_order so ON o.order_no=so.order_no;

SELECT '=== 4. 双扣实证: 同一store同一秒两种source ===' AS h;
SELECT store_id, created_at, COUNT(DISTINCT source) AS src_cnt, GROUP_CONCAT(DISTINCT source) AS srcs, COUNT(*) AS rows_cnt
FROM lc_quota_consumption
WHERE created_at >= NOW() - INTERVAL 14 DAY
GROUP BY store_id, created_at
HAVING src_cnt > 1
ORDER BY created_at DESC LIMIT 10;

SELECT '=== 5. 微信支付流水(最近5条) ===' AS h;
SELECT id, order_id, out_trade_no, platform, amount, status, transaction_id, paid_at
FROM lc_payment_record ORDER BY id DESC LIMIT 5;
