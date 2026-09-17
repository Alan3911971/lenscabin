UPDATE lc_saas_config SET config_value = 'ark-ec7a427b-0f33-44a9-ac13-610e114b6cfc-f97f6', updated_at = NOW() WHERE config_key = 'ai.video.api_key';
SELECT config_key, config_value FROM lc_saas_config WHERE config_key = 'ai.video.api_key';
