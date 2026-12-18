-- ============================================================
-- AI 积分体系 2026-11-30
-- 口径：对外按「动作」扣积分（对标 WorkBuddy 的动作分档），
--       对内继续记 token 用于成本核算；失败不扣分、余额不足直接拦截。
-- 旧表 lc_store_quota_model（token 额度）保留不动，作为历史数据，不再扣减。
-- ============================================================

-- 1. 门店 AI 积分账户（每店一个）
CREATE TABLE IF NOT EXISTS lc_store_ai_credit (
  id              BIGINT       AUTO_INCREMENT PRIMARY KEY,
  store_id        BIGINT       NOT NULL COMMENT '门店ID',
  balance         INT          NOT NULL DEFAULT 0 COMMENT '当前积分余额',
  total_recharged INT          NOT NULL DEFAULT 0 COMMENT '累计充值积分',
  total_consumed  INT          NOT NULL DEFAULT 0 COMMENT '累计消耗积分',
  updated_at      DATETIME(6)  DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),
  UNIQUE KEY uk_store (store_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='门店AI积分账户';

-- 2. 积分流水（充值/赠送/消耗/退还，一笔一条，可对账）
CREATE TABLE IF NOT EXISTS lc_ai_credit_log (
  id            BIGINT       AUTO_INCREMENT PRIMARY KEY,
  store_id      BIGINT       NOT NULL,
  change_amount INT          NOT NULL COMMENT '变动值：正数入账，负数消耗',
  balance_after INT          NOT NULL COMMENT '变动后余额',
  ref_type      VARCHAR(20)  NOT NULL COMMENT 'TOPUP/GIFT/CONSUME/REFUND',
  action_key    VARCHAR(50)  DEFAULT NULL COMMENT '动作键，如 PRODUCT_INTAKE',
  action_name   VARCHAR(100) DEFAULT NULL COMMENT '动作中文名',
  tokens        BIGINT       NOT NULL DEFAULT 0 COMMENT '本次实际token（仅成本核算，不对店主展示）',
  remark        VARCHAR(500) DEFAULT NULL,
  ref_id        BIGINT       DEFAULT NULL COMMENT '外部单据号',
  created_at    DATETIME(6)  DEFAULT CURRENT_TIMESTAMP(6),
  KEY idx_store_time (store_id, created_at),
  KEY idx_action (action_key)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='AI积分流水';

-- 3. 动作定价表（一个动作一个固定分值，店主可预期）
CREATE TABLE IF NOT EXISTS lc_ai_action_price (
  action_key  VARCHAR(50)  NOT NULL PRIMARY KEY,
  action_name VARCHAR(100) NOT NULL,
  credits     INT          NOT NULL DEFAULT 1 COMMENT '每次消耗积分',
  token_cap   BIGINT       NOT NULL DEFAULT 0 COMMENT '参考token上限，仅成本预警',
  enabled     TINYINT      NOT NULL DEFAULT 1,
  note        VARCHAR(200) DEFAULT NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='AI动作积分定价';

INSERT INTO lc_ai_action_price (action_key, action_name, credits, token_cap, note) VALUES
  ('DEFAULT',           '其他AI操作',       1,  4000,  '未登记动作的兜底价'),
  ('BRIEFING',          'AI经营简报',       1,  4000,  '每日经营简报'),
  ('AGENT_CHAT',        'AI对话',           1,  4000,  'AI助手对话，每轮'),
  ('CUSTOMER_SERVICE',  'AI客服回复',       1,  4000,  '面向顾客的自动回复'),
  ('ORDER_ASSIST',      'AI开单助手',       1,  4000,  '开单过程辅助'),
  ('PRODUCT_INTAKE',    '拍照识别建档',     2,  8000,  '拍吊牌/处方单识别，多模态'),
  ('PRODUCT_IMPORT',    '批量导入商品',     3, 12000,  '样册批量出草稿'),
  ('ANALYTICS',         '经营诊断',         3,  8000,  '经营分析解读与建议'),
  ('CONTENT_PIPELINE',  '内容生成',         5, 12000,  '朋友圈/小红书文案与素材'),
  ('MARKETING',         '营销方案',         5, 12000,  '会员分层与触达方案'),
  ('TRYON',             'AI试戴',           1,  2000,  '试戴一次'),
  ('UNIT_TEST',         '内部自测',         0,     0,  '不收费')
ON DUPLICATE KEY UPDATE action_name=VALUES(action_name), credits=VALUES(credits);

-- 4. 已有门店补账户：新店开通送 50 积分；已有的 866 店也补上
INSERT INTO lc_store_ai_credit (store_id, balance, total_recharged, total_consumed)
SELECT s.id, 0, 0, 0 FROM lc_store s
ON DUPLICATE KEY UPDATE lc_store_ai_credit.store_id = lc_store_ai_credit.store_id;

-- 866 店（store_id=4）开通赠送 50 分
INSERT INTO lc_ai_credit_log (store_id, change_amount, balance_after, ref_type, action_name, remark)
SELECT 4, 50, 50, 'GIFT', '开店赠送', '新店开通赠送 50 积分'
WHERE NOT EXISTS (SELECT 1 FROM lc_ai_credit_log WHERE store_id=4 AND ref_type='GIFT');

UPDATE lc_store_ai_credit SET balance=50, total_recharged=50
WHERE store_id=4 AND balance=0
  AND EXISTS (SELECT 1 FROM lc_ai_credit_log WHERE store_id=4 AND ref_type='GIFT');
