-- 激活账号2（1338811348），因为它有正确的ARK API Key
UPDATE lc_volc_account SET active = 1 WHERE id = 2;

-- 将其他账号设置为未激活
UPDATE lc_volc_account SET active = 0 WHERE id != 2;

-- 查询更新后的数据
SELECT id, account_name, account_type, active, ark_api_key, access_key, secret_key, region FROM lc_volc_account;
