-- ============================================================
-- LensCabin 客服系统（消费者端 /api/v1/customer-service）
-- 2026-09-29
-- ============================================================

CREATE TABLE IF NOT EXISTS lc_cs_session (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  site_id BIGINT NOT NULL DEFAULT 1,
  user_id BIGINT NULL,
  user_name VARCHAR(100) NULL,
  phone VARCHAR(20) NULL,
  status VARCHAR(20) NOT NULL DEFAULT 'WAITING',
  agent_assigned VARCHAR(50) NULL,
  created_at DATETIME DEFAULT CURRENT_TIMESTAMP,
  updated_at DATETIME DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  KEY idx_cs_session_user (user_id),
  KEY idx_cs_session_status (status)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='客服会话';

CREATE TABLE IF NOT EXISTS lc_cs_message (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  session_id BIGINT NOT NULL,
  sender VARCHAR(10) NOT NULL COMMENT 'user/ai/human',
  type VARCHAR(10) NOT NULL DEFAULT 'text' COMMENT 'text/image/video',
  content TEXT NOT NULL,
  media_url TEXT NULL,
  created_at DATETIME DEFAULT CURRENT_TIMESTAMP,
  KEY idx_cs_msg_session (session_id, created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='客服消息';
