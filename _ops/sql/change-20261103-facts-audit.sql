-- =============================================================================
-- 变更编号：change-20261103-facts-audit
-- 对应任务：任务板 LC-RELEASE-T4-FACTS（T4 内容 facts 溯源 · 阶段 A）
-- 目标库：lenscabin_com（MySQL 5.7.44）
-- 变更类型：**仅 DDL，只加 1 列（可空）**，不改已有列、不回填数据
-- 计划执行窗口：工作日 22:00-23:00（规范 §10.1）
-- 执行状态：**已执行 2026-11-03 10:58（窗口外，用户明确批准「现在可以上线，不要等晚上」）**
-- 设计稿：docs/T4内容facts溯源_设计稿_v1.md（红线：可空、零回填、不建知识库表）
-- =============================================================================

-- ── 前置：变更前强制备份（规范 §6.2 步骤 1）──────────────────────────────
-- mysqldump --defaults-file=/root/.my.cnf --single-transaction --routines --triggers --no-tablespaces \
--   lenscabin_com > /opt/lenscabin/backup/db/db-lenscabin_com-$(date +%Y%m%d_%H%M%S).sql && gzip $_

-- ── 预检：列必须不存在（MySQL 5.7 无 ADD COLUMN IF NOT EXISTS）──────────
-- 期望返回空集：
-- SELECT COLUMN_NAME FROM information_schema.COLUMNS
--  WHERE TABLE_SCHEMA='lenscabin_com' AND TABLE_NAME='lc_ai_content_pipeline'
--    AND COLUMN_NAME='facts_audit';

-- 注意：新代码实体已加 factsAudit 字段且生产 ddl-auto=update —— 若先部署后加列，
-- 重启时 Hibernate 会自动补列。本脚本先于部署执行，保证口径受控。

ALTER TABLE lc_ai_content_pipeline
    ADD COLUMN facts_audit TEXT NULL
    COMMENT 'T4事实核验结果JSON(step2/3, matched/unsourced/contradicted, 开关facts.audit.enabled)';

-- ── 回查 ─────────────────────────────────────────────────────────────────
-- SHOW COLUMNS FROM lc_ai_content_pipeline LIKE 'facts_audit';
-- 期望：facts_audit | text | YES | | NULL
--
-- ── 回滚 ─────────────────────────────────────────────────────────────────
-- 列可空且旧代码不读写，回滚=保留列+开关关（Spring 属性 facts.audit.enabled=false）。
-- 如确需删列：ALTER TABLE lc_ai_content_pipeline DROP COLUMN facts_audit;
-- ============================================================================
