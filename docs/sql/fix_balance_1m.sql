-- 修正余额为100万
UPDATE lc_store_quota_model SET total_recharged=1000000, balance=1000000, updated_at=NOW() WHERE store_id=1;

-- 删除重复的充值流水，重新插入一条
DELETE FROM lc_quota_consumption WHERE agent_type='SYSTEM_RECHARGE' AND store_id=1;

INSERT INTO lc_quota_consumption (store_id, quota_type, agent_type, model_tokens, tryon_count, remark, source, created_at)
VALUES (1, 'MODEL', 'SYSTEM_RECHARGE', 1000000, 0, '系统充值100万token（AI Agent测试）', 'RECHARGE', NOW());

-- 查询最终结果
SELECT '=== Final Balance ===' as info;
SELECT id, store_id, total_recharged, total_consumed, balance, updated_at FROM lc_store_quota_model WHERE store_id=1;

SELECT '=== Recharge Record ===' as info;
SELECT id, store_id, quota_type, agent_type, model_tokens, remark, source, created_at FROM lc_quota_consumption WHERE agent_type='SYSTEM_RECHARGE' AND store_id=1;
