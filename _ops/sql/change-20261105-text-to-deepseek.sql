-- ============================================================================
-- 变更：文本主线切智云 deepseek-v4.1-flash（2026-11-05 22:55 起草，**未执行**）
-- 触发：用户指令「文字使用 deepseek-v4.1-flash」
-- 状态：**阻塞** —— 该模型的智云 key 在文本端点上 401 Invalid credentials（见下「阻塞证据」），
--       执行本脚本会让全平台 AI 文本功能立即中断，故必须等可用 key 到位后再跑。
-- ============================================================================
-- 阻塞证据（2026-11-05 22:54 实测）：
--   ① GET  https://aigw.telecomjs.com/v1/models          key=sk-4…S6Sz → 401
--   ② POST https://aigw.telecomjs.com/v1/chat/completions key=sk-4…S6Sz
--      → 401 "Request denied by Key Auth check. Invalid credentials"
--   ③ 对照：同一网关、同一端点，用【有效的】视频 key（sk-s…MfXN）打 chat/completions 也 401，
--      而打它自己的 /v1/videos/generations → 200
--      ⇒ 智云按「key 品类 + 端点」双重授权；无法从外部区分「模型名不存在」与「key 无权限」，
--        唯一出路是智云控制台给该模型重新复制/开通一把可用 key。
-- ============================================================================
-- 影响面（切换后生效的三处调用点）：
--   1) mod-merchant  MerchantWxAgentController  → 商家微信 Agent（纯文本，WECHAT_MARKETING）
--   2) mod-ai-agent  BaseAgentPlugin            → 数字员工插件（纯文本走 chatCompletion）
--   3) mod-ai-agent  BaseAgentPlugin            → **带图片时走 chatCompletionWithImages**
--      ⚠ deepseek 系无视觉能力：用户上传图片/PDF 的场景会失败。切换前须确认这些场景是否允许降级，
--        或让含图请求回落到火山 doubao（需代码层分通道，不是配置能解决）。
--   4) GEO 巡检不读本条（走 geo.provider.list 的模型与 key），不受影响。
-- ============================================================================

-- ---------- 0. 备份 ----------
CREATE TABLE IF NOT EXISTS lenscabin_com.lc_saas_config_bak_20261105_textdeepseek AS
SELECT * FROM lenscabin_com.lc_saas_config
WHERE config_key IN ('ai.omniroute.api_url','ai.omniroute.api_key','ai.omniroute.model','ai.omniroute.timeout');
-- 切换前旧值（火山）：api_url=ark.cn-beijing.volces.com/api/v3/chat/completions
--                    api_key=f904…421a  model=doubao-seed-2-1-turbo-260628  timeout=90

-- ---------- 1. 切换（key 必须是智云 deepseek-v4.1-flash 的**已验证可用** key）----------
-- 执行前必须先把 <DEEPSEEK_KEY> 换成实测 200 的那把，禁止直接跑。
UPDATE lenscabin_com.lc_saas_config
SET config_value = 'https://aigw.telecomjs.com/v1/chat/completions', updated_at = NOW()
WHERE config_key = 'ai.omniroute.api_url';

UPDATE lenscabin_com.lc_saas_config
SET config_value = 'deepseek-v4.1-flash', updated_at = NOW()
WHERE config_key = 'ai.omniroute.model';

UPDATE lenscabin_com.lc_saas_config
SET config_value = '<DEEPSEEK_KEY>', updated_at = NOW()
WHERE config_key = 'ai.omniroute.api_key';

-- timeout 保持 90（deepseek-v4.1-flash 为 flash 档，响应通常更快，暂不调整）

-- ---------- 2. 切换后必须验证（缺一不可）----------
-- 2.1 配置落库正确
SELECT config_key, CONCAT(LEFT(config_value,4),'...',RIGHT(config_value,4)) AS fp,
       CHAR_LENGTH(config_value) AS len
FROM lenscabin_com.lc_saas_config
WHERE config_key LIKE 'ai.omniroute.%' ORDER BY config_key;

-- 2.2 真实对话通（纯文本）
-- curl -s -X POST https://aigw.telecomjs.com/v1/chat/completions \
--   -H "Authorization: Bearer <DEEPSEEK_KEY>" -H 'Content-Type: application/json' \
--   -d '{"model":"deepseek-v4.1-flash","messages":[{"role":"user","content":"回复两个字：收到"}],"max_tokens":16}'

-- 2.3 平台侧端到端：商家微信 Agent 发一条消息 + 数字员工跑一次（会扣 token，需用户授权）
--     只验 2.2 不足以证明平台通，因为 ModelRouterService 有配额预扣与流水写入逻辑。

-- ---------- 回滚（一条）----------
-- 从 lc_saas_config_bak_20261105_textdeepseek 整表回写四条，不要手工拼值。

-- ============================================================================
-- 视觉降级说明（配置层无法解决，需代码变更）：
--   若坚持全部走 deepseek，BaseAgentPlugin 含图分支必须改为「视觉请求固定回落火山 doubao」，
--   否则用户上传图片的数字员工任务会 100% 失败。此项未经用户裁决，不在本脚本内。
-- ============================================================================
