SELECT config_key, LEFT(config_value, 80) AS val, description
FROM lc_saas_config
WHERE config_key LIKE 'ai.video%' OR config_key LIKE 'ai.model%' OR config_key LIKE '%vision%' OR config_key LIKE '%seedance%';
