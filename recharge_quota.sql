-- 给门店1充值100次AI试戴额度（测试使用）
UPDATE lc_store_quota_tryon 
SET balance = balance + 100, 
    total_recharged = total_recharged + 100, 
    updated_at = NOW() 
WHERE store_id = 1;

-- 查询更新后的数据
SELECT * FROM lc_store_quota_tryon WHERE store_id = 1;
