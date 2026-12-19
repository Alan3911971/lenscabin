INSERT INTO lc_saas_config (config_key, config_value, description, updated_at)
SELECT 'ai.video.api_url', 'https://ark.cn-beijing.volces.com/api/v3/videos/generations', '豆包视频生成API地址（火山方舟）', NOW()
WHERE NOT EXISTS (SELECT 1 FROM lc_saas_config WHERE config_key = 'ai.video.api_url');

INSERT INTO lc_saas_config (config_key, config_value, description, updated_at)
SELECT 'ai.video.model', 'doubao-seedance-1-0-lite', '豆包视频生成模型', NOW()
WHERE NOT EXISTS (SELECT 1 FROM lc_saas_config WHERE config_key = 'ai.video.model');

INSERT INTO lc_saas_config (config_key, config_value, description, updated_at)
SELECT 'ai.video.api_key', '', '豆包视频生成API Key（火山方舟）', NOW()
WHERE NOT EXISTS (SELECT 1 FROM lc_saas_config WHERE config_key = 'ai.video.api_key');

INSERT INTO lc_saas_config (config_key, config_value, description, updated_at)
SELECT 'ai.video.timeout', '60', '视频生成API超时秒数', NOW()
WHERE NOT EXISTS (SELECT 1 FROM lc_saas_config WHERE config_key = 'ai.video.timeout');
