-- 手动设置账号2的余额为1000元，让余额检查通过
UPDATE lc_volc_account SET balance = '1000', balance_updated_at = NOW() WHERE id = 2;

-- 查询更新后的数据
SELECT id, account_name, account_type, active, balance, balance_updated_at FROM lc_volc_account;
