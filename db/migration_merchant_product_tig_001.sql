-- ============================================================
-- MERCH-PRODUCT-TIG-001: lc_merchant_product 补全字段(tigshop 参考)
-- 新增 13 字段: productNo/marketPrice/costPrice/categoryId/unit/weight/sortOrder/isHot/isNew/isRecommend/video/seoKeywords/barcode
-- 幂等: 基于 information_schema 判断列是否已存在
-- 适用: MySQL 5.7+ / 8.x
-- ============================================================

SET @sql := NULL;
SET @col := '';

-- 货号/编码
SET @col = 'product_no';
SELECT IF(COUNT(*)=0, CONCAT('ALTER TABLE lc_merchant_product ADD COLUMN product_no VARCHAR(50) COMMENT ''货号/编码'''), 'SELECT 1')
  INTO @sql FROM information_schema.COLUMNS WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='lc_merchant_product' AND COLUMN_NAME=@col;
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- 市场价
SET @col = 'market_price';
SELECT IF(COUNT(*)=0, CONCAT('ALTER TABLE lc_merchant_product ADD COLUMN market_price DECIMAL(10,2) COMMENT ''市场价'''), 'SELECT 1')
  INTO @sql FROM information_schema.COLUMNS WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='lc_merchant_product' AND COLUMN_NAME=@col;
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- 成本价
SET @col = 'cost_price';
SELECT IF(COUNT(*)=0, CONCAT('ALTER TABLE lc_merchant_product ADD COLUMN cost_price DECIMAL(10,2) COMMENT ''成本价'''), 'SELECT 1')
  INTO @sql FROM information_schema.COLUMNS WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='lc_merchant_product' AND COLUMN_NAME=@col;
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- 分类ID
SET @col = 'category_id';
SELECT IF(COUNT(*)=0, CONCAT('ALTER TABLE lc_merchant_product ADD COLUMN category_id BIGINT COMMENT ''分类ID'''), 'SELECT 1')
  INTO @sql FROM information_schema.COLUMNS WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='lc_merchant_product' AND COLUMN_NAME=@col;
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- 单位
SET @col = 'unit';
SELECT IF(COUNT(*)=0, CONCAT('ALTER TABLE lc_merchant_product ADD COLUMN unit VARCHAR(20) COMMENT ''单位(副/瓶/盒)'''), 'SELECT 1')
  INTO @sql FROM information_schema.COLUMNS WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='lc_merchant_product' AND COLUMN_NAME=@col;
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- 重量
SET @col = 'weight';
SELECT IF(COUNT(*)=0, CONCAT('ALTER TABLE lc_merchant_product ADD COLUMN weight DECIMAL(10,2) DEFAULT 0 COMMENT ''重量(kg)'''), 'SELECT 1')
  INTO @sql FROM information_schema.COLUMNS WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='lc_merchant_product' AND COLUMN_NAME=@col;
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- 排序
SET @col = 'sort_order';
SELECT IF(COUNT(*)=0, CONCAT('ALTER TABLE lc_merchant_product ADD COLUMN sort_order INT DEFAULT 0 COMMENT ''排序(小在前)'''), 'SELECT 1')
  INTO @sql FROM information_schema.COLUMNS WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='lc_merchant_product' AND COLUMN_NAME=@col;
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- 热销
SET @col = 'is_hot';
SELECT IF(COUNT(*)=0, CONCAT('ALTER TABLE lc_merchant_product ADD COLUMN is_hot TINYINT DEFAULT 0 COMMENT ''热销(1=是)'''), 'SELECT 1')
  INTO @sql FROM information_schema.COLUMNS WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='lc_merchant_product' AND COLUMN_NAME=@col;
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- 新品
SET @col = 'is_new';
SELECT IF(COUNT(*)=0, CONCAT('ALTER TABLE lc_merchant_product ADD COLUMN is_new TINYINT DEFAULT 0 COMMENT ''新品(1=是)'''), 'SELECT 1')
  INTO @sql FROM information_schema.COLUMNS WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='lc_merchant_product' AND COLUMN_NAME=@col;
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- 推荐
SET @col = 'is_recommend';
SELECT IF(COUNT(*)=0, CONCAT('ALTER TABLE lc_merchant_product ADD COLUMN is_recommend TINYINT DEFAULT 0 COMMENT ''推荐(1=是)'''), 'SELECT 1')
  INTO @sql FROM information_schema.COLUMNS WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='lc_merchant_product' AND COLUMN_NAME=@col;
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- 视频
SET @col = 'video';
SELECT IF(COUNT(*)=0, CONCAT('ALTER TABLE lc_merchant_product ADD COLUMN video VARCHAR(500) COMMENT ''视频URL'''), 'SELECT 1')
  INTO @sql FROM information_schema.COLUMNS WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='lc_merchant_product' AND COLUMN_NAME=@col;
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- SEO关键词
SET @col = 'seo_keywords';
SELECT IF(COUNT(*)=0, CONCAT('ALTER TABLE lc_merchant_product ADD COLUMN seo_keywords VARCHAR(200) COMMENT ''SEO关键词'''), 'SELECT 1')
  INTO @sql FROM information_schema.COLUMNS WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='lc_merchant_product' AND COLUMN_NAME=@col;
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- 条码
SET @col = 'barcode';
SELECT IF(COUNT(*)=0, CONCAT('ALTER TABLE lc_merchant_product ADD COLUMN barcode VARCHAR(50) COMMENT ''条码'''), 'SELECT 1')
  INTO @sql FROM information_schema.COLUMNS WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='lc_merchant_product' AND COLUMN_NAME=@col;
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- 索引: 货号/分类/排序
SET @idx := (SELECT COUNT(*) FROM information_schema.STATISTICS WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='lc_merchant_product' AND INDEX_NAME='idx_product_no');
SET @sql := IF(@idx=0, 'ALTER TABLE lc_merchant_product ADD INDEX idx_product_no (product_no)', 'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @idx := (SELECT COUNT(*) FROM information_schema.STATISTICS WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='lc_merchant_product' AND INDEX_NAME='idx_category');
SET @sql := IF(@idx=0, 'ALTER TABLE lc_merchant_product ADD INDEX idx_category (category_id)', 'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;
