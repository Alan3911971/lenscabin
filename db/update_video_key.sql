-- 密钥已于 2026-11-10 移除（不再入库）；执行前用占位符注入，勿再写字面量
UPDATE lc_saas_config SET config_value = '__REDACTED_da3e4e08__', updated_at = NOW() WHERE config_key = 'ai.video.api_key';
SELECT config_key, config_value FROM lc_saas_config WHERE config_key = 'ai.video.api_key';
