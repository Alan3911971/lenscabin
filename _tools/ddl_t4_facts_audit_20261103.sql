-- T4 内容 facts 溯源 · 阶段 A DDL（设计稿 §3：1 列、可空、零回填）
-- 日期：2026-11-03　任务：LC-RELEASE-T4-FACTS
-- 注意：MySQL 5.7 无 ADD COLUMN IF NOT EXISTS，执行前先查列是否存在。
-- 开关：facts.audit.enabled（默认 false；开核验前必须先加列，否则启动 update 模式会自动补列但口径不受控）

-- 0) 预检（应返回空集，说明列还没加）：
-- SELECT COLUMN_NAME FROM information_schema.COLUMNS
--  WHERE TABLE_SCHEMA='lenscabin_com' AND TABLE_NAME='lc_ai_content_pipeline' AND COLUMN_NAME='facts_audit';

-- 1) 加列
ALTER TABLE lc_ai_content_pipeline
    ADD COLUMN facts_audit TEXT NULL COMMENT 'T4事实核验结果JSON(step2/3, matched/unsourced/contradicted)';

-- 2) 回查
-- SHOW COLUMNS FROM lc_ai_content_pipeline LIKE 'facts_audit';

-- 3) 开关说明：核验开关是 Spring 属性 facts.audit.enabled（默认 false），
--    走应用配置文件/启动参数（--facts.audit.enabled=true），不进 lc_saas_config。
--    加列本身无害（可空、零回填）；打开开关后跑 1 条真实任务做写入验证：
--    SELECT facts_audit FROM lc_ai_content_pipeline WHERE task_id='CP...' 应为三态 JSON。
