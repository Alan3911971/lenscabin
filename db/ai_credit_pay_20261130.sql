-- ============================================================
-- AI 积分购买（2026-11-30）
-- 口径：积分买断不过期；平台商户号收款；订单号前缀 AIC
-- ============================================================

CREATE TABLE IF NOT EXISTS lc_ai_credit_package (
  package_key VARCHAR(30)  NOT NULL PRIMARY KEY,
  name        VARCHAR(50)  NOT NULL,
  credits     INT          NOT NULL COMMENT '到账积分',
  price_fen   INT          NOT NULL COMMENT '售价（分）',
  enabled     TINYINT      NOT NULL DEFAULT 1,
  sort_no     INT          NOT NULL DEFAULT 0,
  note        VARCHAR(200) DEFAULT NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='AI积分套餐';

INSERT INTO lc_ai_credit_package (package_key, name, credits, price_fen, sort_no, note) VALUES
  ('AI100',  '100 积分',  100,   990, 1, '适合偶尔用，约 100 次基础操作'),
  ('AI300',  '300 积分',  300,  2500, 2, '最常用，约 300 次基础操作'),
  ('AI1000', '1000 积分', 1000, 6800, 3, '重度使用，单价最低')
ON DUPLICATE KEY UPDATE name=VALUES(name), credits=VALUES(credits), price_fen=VALUES(price_fen), sort_no=VALUES(sort_no), note=VALUES(note);

CREATE TABLE IF NOT EXISTS lc_ai_credit_order (
  id             BIGINT       AUTO_INCREMENT PRIMARY KEY,
  order_no       VARCHAR(40)  NOT NULL COMMENT '订单号，AIC 前缀',
  store_id       BIGINT       NOT NULL,
  package_key    VARCHAR(30)  NOT NULL,
  credits        INT          NOT NULL COMMENT '应到账积分',
  amount_fen     INT          NOT NULL COMMENT '应付金额（分）',
  status         VARCHAR(20)  NOT NULL DEFAULT 'UNPAID' COMMENT 'UNPAID/PAID/CLOSED',
  transaction_id VARCHAR(64)  DEFAULT NULL COMMENT '微信支付单号',
  staff_id       BIGINT       DEFAULT NULL COMMENT '下单店员',
  created_at     DATETIME(6)  DEFAULT CURRENT_TIMESTAMP(6),
  paid_at        DATETIME(6)  DEFAULT NULL,
  UNIQUE KEY uk_order_no (order_no),
  KEY idx_store_time (store_id, created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='AI积分购买订单';
