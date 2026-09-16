SELECT '=== Store Quota ===' as info;
SELECT * FROM lc_store_quota_model WHERE store_id=1;

SELECT '=== Recent Consumption ===' as info;
SELECT * FROM lc_quota_consumption WHERE store_id=1 ORDER BY id DESC LIMIT 5;

SELECT '=== AI Config ===' as info;
SELECT config_key, config_value FROM lc_saas_config WHERE config_key LIKE 'ai.%' OR config_key LIKE '%model%' OR config_key LIKE '%quota%' LIMIT 30;

SELECT '=== All Stores ===' as info;
SELECT id, name, store_type FROM lc_store LIMIT 10;
