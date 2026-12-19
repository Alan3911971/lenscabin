-- PH1-8 会员管理 + PH1-14 分类重构 增量迁移
-- 幂等: 可重复执行 (MySQL 5.7 不支持 IF NOT EXISTS 加列, 用 INFORMATION_SCHEMA 判断)

-- ① lc_store_followup: 新增 member_id 列 (自动生成 7/30/90 天回访任务时关联会员)
SET @has_member_id := (
  SELECT COUNT(*) FROM INFORMATION_SCHEMA.COLUMNS
  WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'lc_store_followup' AND COLUMN_NAME = 'member_id'
);
SET @sql := IF(@has_member_id = 0,
  'ALTER TABLE lc_store_followup ADD COLUMN member_id BIGINT DEFAULT NULL AFTER order_id',
  'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- followup_type 新增枚举值: 7DAY / 30DAY / 90DAY (VARCHAR(30) 无需 DDL 变更)

-- ② lc_category: 新增 category_type 列 (FRAME/LENS/FUNCTION, NULL=旧电商分类)
SET @has_cat_type := (
  SELECT COUNT(*) FROM INFORMATION_SCHEMA.COLUMNS
  WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'lc_category' AND COLUMN_NAME = 'category_type'
);
SET @sql := IF(@has_cat_type = 0,
  'ALTER TABLE lc_category ADD COLUMN category_type VARCHAR(20) DEFAULT NULL AFTER site_id',
  'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- 索引: 分类按 (site_id, category_type, sort_order) 树形查询
SET @has_idx := (
  SELECT COUNT(*) FROM INFORMATION_SCHEMA.STATISTICS
  WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'lc_category' AND INDEX_NAME = 'idx_cat_site_type'
);
SET @sql := IF(@has_idx = 0,
  'ALTER TABLE lc_category ADD INDEX idx_cat_site_type (site_id, category_type, sort_order)',
  'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;
