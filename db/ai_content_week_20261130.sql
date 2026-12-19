-- ============================================================
-- 一周内容包（2026-11-30）
-- 一周一份，首次生成扣 CONTENT_PIPELINE 积分；同周重复打开读缓存不扣分。
-- ============================================================

CREATE TABLE IF NOT EXISTS lc_ai_content_week (
  id           BIGINT AUTO_INCREMENT PRIMARY KEY,
  store_id     BIGINT      NOT NULL,
  week_start   DATE        NOT NULL COMMENT '该周周一',
  items_json   TEXT        DEFAULT NULL COMMENT '7 条素材',
  ai_used      TINYINT     NOT NULL DEFAULT 0,
  credits      INT         NOT NULL DEFAULT 0,
  created_at   DATETIME(6) DEFAULT CURRENT_TIMESTAMP(6),
  UNIQUE KEY uk_store_week (store_id, week_start)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='AI一周内容包';
