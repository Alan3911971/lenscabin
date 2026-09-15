UPDATE lc_saas_config SET config_value = 'sk-d57065a6f41ca163-3c5bc7-a476a3b5', updated_at = NOW() WHERE config_key = 'ai.omniroute.api_key';
SELECT config_key, config_value FROM lc_saas_config WHERE config_key LIKE 'ai.omniroute%';
