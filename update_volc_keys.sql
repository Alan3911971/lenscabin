-- 密钥已于 2026-11-10 移除（不再入库）；执行前用占位符注入，勿再写字面量
-- 更新1338811348账号的密钥信息
UPDATE lc_volc_account 
SET 
  access_key = '__REDACTED_a4e46de6__',
  secret_key = '__REDACTED_e099ab20__',
  ark_api_key = '__REDACTED_7e9dc3b6__',
  updated_at = NOW()
WHERE account_name = '1338811348';

-- 验证更新结果
SELECT id, account_name, account_type, active, 
       LEFT(access_key, 20) as access_key_preview,
       LEFT(secret_key, 20) as secret_key_preview,
       LEFT(ark_api_key, 20) as ark_api_key_preview,
       balance
FROM lc_volc_account 
WHERE account_name = '1338811348';
