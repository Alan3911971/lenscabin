-- 激活1338811348账号（bit(1)类型需要使用b'1'）
UPDATE lc_volc_account SET active = b'1' WHERE account_name = '1338811348';

-- 同时禁用其他账号，确保只有一个激活账号
UPDATE lc_volc_account SET active = b'0' WHERE account_name != '1338811348';

-- 验证结果
SELECT id, account_name, account_type, active, balance, 
       LEFT(access_key, 15) as ak_preview,
       LEFT(secret_key, 15) as sk_preview,
       LEFT(ark_api_key, 15) as ark_preview
FROM lc_volc_account;
