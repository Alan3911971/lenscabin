-- ============================================================
-- 每日经营简报缓存（2026-11-30）
-- 目的：一天一张卡，首次打开调 AI 生成并落库；当天重复打开直接读缓存，不重复扣分。
-- ============================================================

CREATE TABLE IF NOT EXISTS lc_store_ai_briefing (
  id           BIGINT AUTO_INCREMENT PRIMARY KEY,
  store_id     BIGINT       NOT NULL,
  brief_date   DATE         NOT NULL COMMENT '简报归属日（当日）',
  stats_json   TEXT         DEFAULT NULL COMMENT '昨日实绩+环比+待办原始数据',
  summary      VARCHAR(500) DEFAULT NULL COMMENT 'AI 一句话总结',
  todos_json   VARCHAR(2000) DEFAULT NULL COMMENT '三条行动建议',
  ai_used      TINYINT      NOT NULL DEFAULT 0 COMMENT '1=AI生成 0=规则兜底',
  credits      INT          NOT NULL DEFAULT 0 COMMENT '本次消耗积分',
  created_at   DATETIME(6)  DEFAULT CURRENT_TIMESTAMP(6),
  UNIQUE KEY uk_store_date (store_id, brief_date)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='AI每日经营简报';
