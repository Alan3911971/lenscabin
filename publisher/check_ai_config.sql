SELECT config_key, LEFT(config_value, 200) AS val FROM lc_saas_config
WHERE config_key LIKE 'ai.%' ORDER BY config_key;
