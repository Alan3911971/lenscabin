-- 密钥已于 2026-11-10 移除（不再入库）；执行前用占位符注入，勿再写字面量
-- ============================================================================
-- 变更：绑定智云视频模型 doubao-seedance-2-0-mini 的新密钥（2026-11-05 22:42 已执行）
-- 执行人：workbuddy-agent   触发：用户提供密钥并指示「绑定后 SaaS 后台」
-- 影响面：仅 2 行配置值，无表结构变更、无服务重启（getConfigValue 每次查库，无缓存）
-- ============================================================================
-- 前置事实（实测，非推断）：
--   1) 视频线本来就是智云：ai.video.api_url = https://aigw.telecomjs.com/v1/videos/generations
--      key 形态 sk-…（35 位）；火山方舟 key 是 UUID 形态 f904…421a（36 位，无 sk- 前缀）
--   2) 新旧两把视频 key 均能真实出片（4s / 720p / 9:16 / audio，completion_tokens=87300）
--      ⇒ 本次是「换凭证」，不是「修失效」
--   3) 该 key 的 GET /v1/models 只列 3 个 seedance 模型 ⇒ 视频专用 key，不可用于文本线（坑 #212）
-- ============================================================================

-- ---------- 0. 备份（已执行，表保留）----------
CREATE TABLE IF NOT EXISTS lenscabin_com.lc_saas_config_bak_20261105_videokey AS
SELECT * FROM lenscabin_com.lc_saas_config
WHERE config_key IN ('ai.video.api_key');            -- 旧值 sk-M…4Cue

INSERT INTO lenscabin_com.lc_saas_config_bak_20261105_videokey
SELECT * FROM lenscabin_com.lc_saas_config
WHERE config_key = 'geo.provider.list';              -- 1105 字节 JSON，含 7 个模型

-- ---------- 1. 视频线主键（VideoGenerationService 唯一读取点）----------
UPDATE lenscabin_com.lc_saas_config
SET config_value = '__REDACTED_3470604b__', updated_at = NOW()
WHERE config_key = 'ai.video.api_key';

-- ---------- 2. 后台供应商清单同模型行（口径一致，避免两套凭证）----------
-- 用 JSON_SET 定位到 model_seller.models 中 code = doubao-seedance-2-0-mini-260615 的那一项
-- 实际执行走 python3 改 JSON（已校验「变更路径 = [0]/models[6]/apiKey」唯一一处），
-- 此处仅登记等价语义，便于审计复现：
--   UPDATE lc_saas_config
--   SET config_value = <python 重写后的 JSON>, updated_at = NOW()
--   WHERE config_key = 'geo.provider.list';

-- ---------- 3. 验证 ----------
SELECT config_key,
       CONCAT(LEFT(config_value,4),'...',RIGHT(config_value,4)) AS fp,
       CHAR_LENGTH(config_value) AS len,
       updated_at
FROM lenscabin_com.lc_saas_config
WHERE config_key IN ('ai.video.api_key','ai.video.api_url','ai.video.model');

-- 期望：ai.video.api_key = sk-s...MfXN len=35；api_url 仍是 aigw.telecomjs.com；model 仍是 doubao-seedance-2-0-mini-260615

-- ---------- 回滚 ----------
-- UPDATE lenscabin_com.lc_saas_config SET config_value =
--   (SELECT config_value FROM lenscabin_com.lc_saas_config_bak_20261105_videokey
--     WHERE config_key='ai.video.api_key' LIMIT 1), updated_at = NOW()
-- WHERE config_key = 'ai.video.api_key';
-- 供应商清单同理从备份表取 geo.provider.list 原值整段写回（不要手工拼 JSON）。

-- ============================================================================
-- 未处理（待裁决）：
--   tryon.zy.seedance-a.key（len=36，fingerprint sk-MIP8…，与任何在用的 key 都不一致，
--   全库无代码读取方 = 死键）。本次未动，避免制造第三套口径。
-- ============================================================================
