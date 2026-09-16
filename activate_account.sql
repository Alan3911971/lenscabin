-- 激活1338811348账号
UPDATE lc_volc_account SET active=1 WHERE account_name='1338811348';

-- 验证结果
SELECT id, account_name, account_type, active, balance FROM lc_volc_account;
