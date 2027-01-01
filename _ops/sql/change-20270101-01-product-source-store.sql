-- =============================================================================
-- 2027-01-01 商品门店归属隔离（LC-APP-GOODS-STORE-SCOPE-0101）
-- 口径：App 商品页 = 商家商品库同步 + 本门店新建，不含其它门店新建的商品
-- 实现：NULL = 商家商品库同步（全部门店可见）；非 NULL = 建档门店 ID（仅本店可见）
-- 存量 44 条无历史门店归属证据，一律保持 NULL（视作商家商品库同步），不凭 id 猜测归属
-- 执行前先查 information_schema 确认列不存在（MySQL 无 ADD COLUMN IF NOT EXISTS）
-- =============================================================================
ALTER TABLE lc_merchant_product
  ADD COLUMN source_store_id BIGINT NULL COMMENT '门店新建商品归属门店ID；NULL=商家商品库同步，全店可见';

CREATE INDEX idx_lc_mp_source_store ON lc_merchant_product (source_store_id);
