-- ============================================================================
-- 2026-10-18 店员端 App：现场建档商品日志表
--
-- 为什么建：记录页有个「现场建档」tab 统计"本月被录入几次 → 补货线索"，
--          但**系统里根本没有建档日志**，App 的「＋ 现场建档」也只是弹窗不落库。
--          没有这张表 = 现场建档这件事完全不可追溯，出问题（价格填错）无从查证。
--
-- 注意：生产是 ddl-auto: validate，**必须手工执行本脚本**，不加列不建表。
--       加了实体字段但没建列 → 服务起不来（validate 会校验列是否存在）。
-- ============================================================================

-- 商品建档日志
CREATE TABLE IF NOT EXISTS `lc_product_create_log` (
  `id`            bigint(20)   NOT NULL AUTO_INCREMENT,
  `factory_id`    bigint(20)   NOT NULL COMMENT '商品归属工厂（lc_merchant_product.factory_id）',
  `product_id`    bigint(20)   DEFAULT NULL COMMENT '建出来的商品ID',
  `store_id`      bigint(20)   DEFAULT NULL COMMENT '建档门店（哪个店员在建）',
  `staff_id`      bigint(20)   DEFAULT NULL COMMENT '建档员工',
  `product_name`  varchar(200) NOT NULL COMMENT '商品名（冗余存一份，商品改名后仍可追溯）',
  `retail_price`  decimal(10,2) NOT NULL COMMENT '售价',
  `cost_price`    decimal(10,2) DEFAULT NULL COMMENT '成本价',
  `product_type`  varchar(20)  DEFAULT NULL COMMENT 'FRAME/LENS/成镜等',
  `product_category` varchar(50) DEFAULT NULL COMMENT '镜框/镜片/护理等',
  `barcode`       varchar(100) DEFAULT NULL COMMENT '条码',
  `need_processing` tinyint(1)  DEFAULT NULL COMMENT '是否需要加工：1=勾选 0=没勾 NULL=没设置（三态，别用 IFNULL(x,0) 判断）',
  `tag_photo_url` varchar(500) DEFAULT NULL COMMENT '标签照URL（店长事后审价格的唯一依据）',
  `source`        varchar(20)  DEFAULT 'APP' COMMENT '建档来源：APP / BACKEND',
  `audit_status`  varchar(20)  DEFAULT 'NONE' COMMENT 'NONE=不审核(2026-10-18 用户定)；预留 APPROVED/REJECTED',
  `created_at`    datetime     DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  KEY `idx_factory_time` (`factory_id`, `created_at`),
  KEY `idx_product` (`product_id`),
  KEY `idx_staff` (`staff_id`),
  KEY `idx_store_time` (`store_id`, `created_at`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='商品现场建档日志';

-- 索引：补货线索要按"商品名 + 次数"聚合
CREATE INDEX `idx_pcl_name` ON `lc_product_create_log` (`product_name`);

-- ============================================================================
-- 回滚
-- ============================================================================
-- DROP TABLE IF EXISTS `lc_product_create_log`;
