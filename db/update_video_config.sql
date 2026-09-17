UPDATE lc_saas_config SET config_value = 'https://ark.cn-beijing.volces.com/api/v3/contents/generations/tasks', updated_at = NOW() WHERE config_key = 'ai.video.api_url';
UPDATE lc_saas_config SET config_value = 'doubao-seedance-1-0-pro-250528', updated_at = NOW() WHERE config_key = 'ai.video.model';
SELECT config_key, config_value FROM lc_saas_config WHERE config_key LIKE 'ai.video%';
