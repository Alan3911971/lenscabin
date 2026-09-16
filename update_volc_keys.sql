-- 更新1338811348账号的密钥信息
UPDATE lc_volc_account 
SET 
  access_key = 'AKLTMGFlYjlkM2YwY2Q5NGMyMWEwYWRmZmEwZWNhODhlNjQ',
  secret_key = 'TVRRNVltRmtOMkZrWXpZNE5HVmlNV0UxTUdRMU5ERmlabVUxWlRsaFptSQ==',
  ark_api_key = 'ark-5d503a5f-6563-4a68-9036-d75b7932361d-a4ae5',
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
