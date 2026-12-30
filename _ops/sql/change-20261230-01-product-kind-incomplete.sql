-- ============================================================================
-- 变更：lc_merchant_product 增加「套餐组成」与「待补全」字段
-- 触发：用户 2026-12-30「自定义商品开单完成后要求补全商品信息，正式进商品列表库；
--       商品列表必须区分成品、套餐、镜架、镜片；自定义商品自动入库、开单后自动出库；
--       没补全信息不能在商城上架」
-- 影响面：仅加 3 列，不改任何已有行；存量商品 info_incomplete 默认 0，不受上架闸门影响
-- 为什么必须手写 DDL：生产 mod-merchant 的 application-prod.yml 是 ddl-auto=validate，
--   实体加了字段而库里没有列，服务启动直接失败。
-- 注意：MySQL 5.7 不支持 ADD COLUMN IF NOT EXISTS；执行前先核对列不存在
-- ============================================================================

-- 执行前核对：应返回 0 行（3 列均不存在）
SELECT COLUMN_NAME
  FROM information_schema.COLUMNS
 WHERE TABLE_SCHEMA = 'lenscabin_com'
   AND TABLE_NAME = 'lc_merchant_product'
   AND COLUMN_NAME IN ('package_items_json','info_incomplete','source_order_no');

-- DDL（与 MerchantProduct.java 字段一一对应）
ALTER TABLE lenscabin_com.lc_merchant_product
  ADD COLUMN package_items_json TEXT NULL
      COMMENT '套餐组成 JSON（仅 type=PACKAGE 有意义）：[{"productId":1,"name":"…","type":"FRAME","qty":1}]',
  ADD COLUMN info_incomplete TINYINT(1) NOT NULL DEFAULT 0
      COMMENT '1=AI 开单自定义商品自动建档，规格/品牌/成本未知，禁止置 status=ACTIVE 上架商城',
  ADD COLUMN source_order_no varchar(50) NULL
      COMMENT '自定义商品来源单号（AI 开单自动建档时写入，便于回溯）';

-- 执行后核对：应返回 3 行
SELECT COLUMN_NAME, COLUMN_TYPE, IS_NULLABLE, COLUMN_DEFAULT
  FROM information_schema.COLUMNS
 WHERE TABLE_SCHEMA = 'lenscabin_com'
   AND TABLE_NAME = 'lc_merchant_product'
   AND COLUMN_NAME IN ('package_items_json','info_incomplete','source_order_no')
 ORDER BY COLUMN_NAME;

-- 存量核对：info_incomplete 应全为 0（不得误标存量商品为待补全）
SELECT info_incomplete, COUNT(*) AS cnt
  FROM lenscabin_com.lc_merchant_product
 GROUP BY info_incomplete;

-- 回滚（仅在未写入自定义商品前使用）：
-- ALTER TABLE lenscabin_com.lc_merchant_product
--   DROP COLUMN package_items_json, DROP COLUMN info_incomplete, DROP COLUMN source_order_no;
