-- 2026-10-27 处置 3 笔 9 月历史 PENDING 充值单
-- 依据（不是推断，是微信官方查单）：
--   orderquery 三个 out_trade_no 均返回 trade_state=CLOSED（订单已关闭，超时未支付）
--   无 transaction_id / total_fee / time_end，即从未成交
-- 交叉验证：lc_quota_consumption 全表无任何 TRYON 类型 RECHARGE 流水 → 未入过账
-- 处置：置 VOID，confirmed_by 落查单结论，remark 追加核查说明，全部留审计痕迹
-- 安全：只动 payment_status='PENDING' 的行，重复执行影响 0 行

SELECT '=== 处置前 ===' AS step;
SELECT id, payment_status, total_amount, LEFT(remark, 80) AS remark FROM lc_store_quota_purchase ORDER BY id;

UPDATE lc_store_quota_purchase
SET payment_status = 'VOID',
    confirmed_by   = 'orderquery=CLOSED未支付(1027核查)',
    confirmed_at   = NOW(6),
    remark         = CONCAT(IFNULL(remark, ''), ' [2026-10-27 核查：微信 CLOSED 未支付，作废]')
WHERE id IN (1, 2, 3)
  AND payment_status = 'PENDING';

SELECT '=== 影响行数（应为 3）===' AS step;
SELECT ROW_COUNT() AS updated_rows;

SELECT '=== 处置后 ===' AS step;
SELECT id, payment_status, total_amount, confirmed_by, confirmed_at, remark
FROM lc_store_quota_purchase ORDER BY id;

SELECT '=== 余额复核（应一分未动）===' AS step;
SELECT 'TRYON' AS pool, id, store_id, balance, total_recharged, total_consumed FROM lc_store_quota_tryon WHERE store_id = 1
UNION ALL
SELECT 'MODEL', id, store_id, balance, total_recharged, total_consumed FROM lc_store_quota_model WHERE store_id = 1;
