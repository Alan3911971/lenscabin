-- 2026-11-03 流水线步骤时间戳（大屏「平均生产时长」真源 + T4 facts 前置）
-- MySQL 5.7：无 ADD COLUMN IF NOT EXISTS，重复执行会报错 → 先查列再跑
-- 执行顺序铁律：本 DDL 必须先于 mod-merchant 新 jar 生效（生产 ddl-auto=validate，
-- 实体有列而库里没有 → 服务启动失败）
-- 表仅 ~10 行，ALTER 秒级完成

SELECT '--- 执行前检查：应返回 0 行（列不存在） ---'
;
SELECT column_name FROM information_schema.columns
WHERE table_schema = 'lenscabin_com' AND table_name = 'lc_ai_content_pipeline'
  AND column_name LIKE 'step%_started_at';

ALTER TABLE lc_ai_content_pipeline ADD COLUMN step1_started_at DATETIME NULL;
ALTER TABLE lc_ai_content_pipeline ADD COLUMN step1_completed_at DATETIME NULL;
ALTER TABLE lc_ai_content_pipeline ADD COLUMN step2_started_at DATETIME NULL;
ALTER TABLE lc_ai_content_pipeline ADD COLUMN step2_completed_at DATETIME NULL;
ALTER TABLE lc_ai_content_pipeline ADD COLUMN step3_started_at DATETIME NULL;
ALTER TABLE lc_ai_content_pipeline ADD COLUMN step3_completed_at DATETIME NULL;
ALTER TABLE lc_ai_content_pipeline ADD COLUMN step4_started_at DATETIME NULL;
ALTER TABLE lc_ai_content_pipeline ADD COLUMN step4_completed_at DATETIME NULL;
ALTER TABLE lc_ai_content_pipeline ADD COLUMN step5_started_at DATETIME NULL;
ALTER TABLE lc_ai_content_pipeline ADD COLUMN step5_completed_at DATETIME NULL;

-- 存量 10 行不回填（当时未记录真实时间，回填=造数）。新任务自动写入。

SELECT '--- 执行后检查：应返回 10 行 ---';
SELECT column_name FROM information_schema.columns
WHERE table_schema = 'lenscabin_com' AND table_name = 'lc_ai_content_pipeline'
  AND (column_name LIKE 'step%_started_at' OR column_name LIKE 'step%_completed_at')
ORDER BY column_name;
