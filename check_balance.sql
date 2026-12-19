-- 查询火山账号的余额
SELECT id, account_name, account_type, active, balance, balance_updated_at FROM lc_volc_account;

-- 查询门店试戴额度
SELECT * FROM lc_store_quota_tryon;
