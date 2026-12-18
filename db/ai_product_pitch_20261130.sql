-- 认货卡：每款商品「跟朋友怎么说」的话术缓存（2026-11-30）
-- 生成一次存一次，同一店同一款只扣一次分
CREATE TABLE IF NOT EXISTS lc_ai_product_pitch (
  id BIGINT NOT NULL AUTO_INCREMENT,
  store_id BIGINT NOT NULL COMMENT '门店 id',
  product_id BIGINT NOT NULL COMMENT 'lc_merchant_product.id',
  product_no VARCHAR(64) DEFAULT NULL COMMENT '型号+编号快照',
  pitch TEXT COMMENT '跟朋友怎么说（AI 生成）',
  model_name VARCHAR(64) DEFAULT NULL,
  created_at DATETIME DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  UNIQUE KEY uk_store_product (store_id, product_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='商品认货话术缓存';

-- 回滚
-- DROP TABLE IF EXISTS lc_ai_product_pitch;
