SELECT config_key, LEFT(config_value, 80) AS val, description
FROM lc_saas_config
WHERE config_key NOT LIKE 'ai.video%' AND (config_key LIKE '%tryon%' OR config_key LIKE '%face%' OR config_key LIKE '%vision%' OR config_key LIKE '%model%' OR config_key LIKE '%ai.%');
