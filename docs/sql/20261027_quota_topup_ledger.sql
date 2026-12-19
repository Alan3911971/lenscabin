-- ============================================================
-- 额度充值台账 lc_quota_topup
-- 目的：所有「钱/额度进来」的动作必须有凭证，与 lc_quota_consumption（花出去）配对
-- 对账恒等式：balance = SUM(topup.amount WHERE status='EFFECTIVE') - SUM(消耗)
--
-- 背景（2026-10-27）：
--   门店1 模型额度 total_recharged=2,000,000，但流水里只有 100 万有凭证（id=11, source=RECHARGE）
--   门店1 试戴额度 total_recharged=701，完全没有凭证
--   原微信回调把充值凭证塞进 lc_quota_consumption(source=RECHARGE)，语义混，已改为本表
--
-- MySQL 5.7 语法（无 ADD COLUMN IF NOT EXISTS / 无 REGEXP_REPLACE）
-- ============================================================

CREATE TABLE IF NOT EXISTS `lc_quota_topup` (
  `id`            BIGINT       NOT NULL AUTO_INCREMENT,
  `store_id`      BIGINT       DEFAULT NULL COMMENT '门店ID；工厂批发充值时为 NULL',
  `factory_id`    BIGINT       DEFAULT NULL COMMENT '工厂ID；纯 SaaS 直连时为 NULL',
  `quota_type`    VARCHAR(20)  NOT NULL COMMENT 'MODEL / TRYON',
  `amount`        BIGINT       NOT NULL COMMENT '入账数量：token 数 或 试戴次数',
  `channel`       VARCHAR(32)  NOT NULL COMMENT 'WECHAT_PAY / SAAS_MANUAL / ADJUST_LEGACY / LEGACY_MIGRATED / PROMO',
  `unit_price`    DECIMAL(12,6) DEFAULT NULL COMMENT '单价（元/token 或 元/次），历史调整可为空',
  `total_amount`  DECIMAL(12,2) DEFAULT NULL COMMENT '实付金额（元），历史调整可为空',
  `payment_ref`   VARCHAR(64)  DEFAULT NULL COMMENT '外部支付单号（微信 out_trade_no），用于幂等与追溯',
  `status`        VARCHAR(16)  NOT NULL DEFAULT 'EFFECTIVE' COMMENT 'EFFECTIVE / REVOKED',
  `balance_after` BIGINT       DEFAULT NULL COMMENT '入账后余额快照，便于回溯',
  `operator`      VARCHAR(64)  DEFAULT NULL COMMENT '操作人',
  `remark`        VARCHAR(500) DEFAULT NULL,
  `created_at`    DATETIME(6)  DEFAULT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_topup_payref` (`payment_ref`),
  KEY `idx_topup_store_type` (`store_id`, `quota_type`),
  KEY `idx_topup_created` (`created_at`),
  KEY `idx_topup_factory` (`factory_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='额度充值台账（入账凭证）';
