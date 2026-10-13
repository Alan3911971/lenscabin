-- ============================================================
-- GEO token 计费 · 增量 DDL（复用 AI 试戴门店额度体系）
-- 目标库：lenscabin_com（生产 MySQL 5.7）
-- 决策（2026-10-13 用户拍板）：
--   1. GEO 消耗复用门店 token 池 lc_store_quota_model（不新建账户表）
--   2. 门店 token 由 SaaS 后台直销（绕过工厂转售）
--   3. 合同套餐收款走线下，签约后由 SaaS 后台手工充 token 到账
-- ⚠️ 执行前必须备份：
--   mysqldump -ulenscabin_com -plenscabin_com lenscabin_com > bak_geo_token_$(date +%Y%m%d).sql
-- ⚠️ MySQL 5.7 无 ADD COLUMN IF NOT EXISTS，执行前先跑第 0 节检查列是否已存在
-- ============================================================


-- ---------- 0. 执行前检查（先跑这段，返回空行才继续） ----------
SELECT TABLE_NAME, COLUMN_NAME FROM information_schema.COLUMNS
 WHERE TABLE_SCHEMA = 'lenscabin_com'
   AND ((TABLE_NAME = 'lc_store_quota_purchase' AND COLUMN_NAME = 'seller_type')
     OR (TABLE_NAME = 'lc_geo_inspect_run'     AND COLUMN_NAME IN ('model_tokens','quota_consumption_id'))
     OR (TABLE_NAME = 'lc_geo_article'         AND COLUMN_NAME IN ('model_tokens','quota_consumption_id'))
     OR (TABLE_NAME = 'lc_quota_consumption'   AND COLUMN_NAME = 'geo_project_id'));


-- ---------- 1. 门店购买单：新增卖家类型（SaaS 直销 / 工厂转售） ----------
-- seller_type = SAAS    → 门店付款给平台，确认时**只加门店余额，不扣工厂池**
-- seller_type = FACTORY → 沿用老逻辑，确认时扣工厂余额、加门店余额
ALTER TABLE `lc_store_quota_purchase`
  ADD COLUMN `seller_type` VARCHAR(20) NOT NULL DEFAULT 'FACTORY'
  COMMENT '卖家类型：FACTORY工厂转售 / SAAS平台直销' AFTER `factory_id`;

-- ---------- 2. GEO 巡检批次：记本轮 token 消耗 + 关联扣费流水 ----------
ALTER TABLE `lc_geo_inspect_run`
  ADD COLUMN `model_tokens` BIGINT NOT NULL DEFAULT 0 COMMENT '本轮巡检消耗 token 数',
  ADD COLUMN `quota_consumption_id` BIGINT DEFAULT NULL COMMENT '关联 lc_quota_consumption.id';

-- ---------- 3. GEO 稿件：记生成该稿件的 token 消耗 + 关联扣费流水 ----------
ALTER TABLE `lc_geo_article`
  ADD COLUMN `model_tokens` BIGINT NOT NULL DEFAULT 0 COMMENT '生成该稿件消耗 token 数',
  ADD COLUMN `quota_consumption_id` BIGINT DEFAULT NULL COMMENT '关联 lc_quota_consumption.id';

-- ---------- 4. 消耗流水：补 GEO 维度（agent_type / source 已是 VARCHAR(50)，无需改类型） ----------
-- 约定取值（不建枚举，代码层约束）：
--   lc_quota_consumption.quota_type = 'MODEL'
--   lc_quota_consumption.agent_type = 'GEO'
--   lc_quota_consumption.source     = 'GEO_PROBE'（四模型探针/巡检）
--                                     'GEO_ARTICLE'（稿件生成）
--                                     'GEO_REPORT'（复盘报告）
--   lc_quota_consumption.ref_id     = lc_geo_inspect_run.id / lc_geo_article.id
ALTER TABLE `lc_quota_consumption`
  ADD COLUMN `geo_project_id` BIGINT DEFAULT NULL COMMENT '关联 lc_geo_project.id，便于按项目对账',
  ADD INDEX `idx_qc_agent` (`agent_type`),
  ADD INDEX `idx_qc_geo` (`geo_project_id`);


-- ============================================================
-- 扣费必须走原子 UPDATE，禁止读-改-写（GEO 单次消耗量大，并发会超扣）
-- ============================================================
-- UPDATE lc_store_quota_model
--    SET balance = balance - ?,
--        total_consumed = total_consumed + ?
--  WHERE store_id = ? AND balance >= ?;
-- 影响行数 = 0 即余额不足，业务侧直接拒绝执行，不做负余额。


-- ============================================================
-- 回滚脚本（如需撤销）
-- ============================================================
-- ALTER TABLE `lc_store_quota_purchase` DROP COLUMN `seller_type`;
-- ALTER TABLE `lc_geo_inspect_run` DROP COLUMN `model_tokens`, DROP COLUMN `quota_consumption_id`;
-- ALTER TABLE `lc_geo_article`     DROP COLUMN `model_tokens`, DROP COLUMN `quota_consumption_id`;
-- ALTER TABLE `lc_quota_consumption` DROP INDEX `idx_qc_agent`, DROP INDEX `idx_qc_geo`, DROP COLUMN `geo_project_id`;

-- ============================================================
-- 实测修正（2026-10-13 10:55）：生产 lc_quota_consumption 的列名是
-- agent_type（下划线），不是驼峰 agentType。索引名已同步修正。
-- ============================================================
