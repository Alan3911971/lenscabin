INSERT IGNORE INTO lc_saas_config (config_key, config_value, description, updated_at) VALUES
('ai.omniroute.api_url', 'http://lingdie.com:20128/v1/chat/completions', 'OmniRoute API地址', NOW()),
('ai.omniroute.model', 'high-availability', 'OmniRoute模型名称', NOW()),
('ai.omniroute.api_key', 'omniroute', 'OmniRoute API Key', NOW()),
('ai.omniroute.timeout', '60', 'OmniRoute超时时间(秒)', NOW());

SELECT config_key, config_value FROM lc_saas_config WHERE config_key LIKE 'ai.omniroute%';
