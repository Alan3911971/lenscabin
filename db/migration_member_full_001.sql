-- MEMBER-FULL-001: lc_store_member 全渠道会员改造 (2026-08-16 codex-d1)
-- 幂等: information_schema 判断
SET @has_channel = (SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'lc_store_member' AND COLUMN_NAME = 'channel');
SET @sql = IF(@has_channel = 0, 'ALTER TABLE lc_store_member ADD COLUMN channel VARCHAR(20) NOT NULL DEFAULT ''MANUAL'' COMMENT ''渠道: ONLINE/TRYON/MANUAL/OFFLINE''', 'SELECT 1');
PREPARE s1 FROM @sql; EXECUTE s1; DEALLOCATE PREPARE s1;

SET @has_user_id = (SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'lc_store_member' AND COLUMN_NAME = 'user_id');
SET @sql = IF(@has_user_id = 0, 'ALTER TABLE lc_store_member ADD COLUMN user_id BIGINT NULL COMMENT ''关联 lc_site_user.id (可空)''', 'SELECT 1');
PREPARE s1 FROM @sql; EXECUTE s1; DEALLOCATE PREPARE s1;

SET @has_idx = (SELECT COUNT(*) FROM information_schema.STATISTICS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'lc_store_member' AND INDEX_NAME = 'idx_store_channel');
SET @sql = IF(@has_idx = 0, 'ALTER TABLE lc_store_member ADD INDEX idx_store_channel (store_id, channel)', 'SELECT 1');
PREPARE s1 FROM @sql; EXECUTE s1; DEALLOCATE PREPARE s1;