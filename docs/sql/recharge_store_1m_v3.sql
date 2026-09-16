-- 充值100万token
UPDATE lc_store_quota_model
SET total_recharged = total_recharged + 1000000,
    balance = balance + 1000000,
    updated_at = NOW()
WHERE store_id = 1;

-- 记录充值流水
INSERT INTO lc_quota_consumption (store_id, quota_type, agent_type, model_tokens, tryon_count, remark, source, created_at)
VALUES (1, 'MODEL', 'SYSTEM_RECHARGE', 1000000, 0, '系统充值100万token（AI Agent测试）', 'RECHARGE', NOW());

-- 查询充值后结果
SELECT '=== After Recharge ===' as info;
SELECT id, store_id, total_recharged, total_consumed, balance, updated_at FROM lc_store_quota_model WHERE store_id=1;

SELECT '=== Recent Consumption ===' as info;
SELECT id, store_id, quota_type, agent_type, model_tokens, tryon_count, remark, source, created_at FROM lc_quota_consumption WHERE store_id=1 ORDER BY id DESC LIMIT 3;
