-- ============================================================
-- MEMBER-CENTER-DB-003: 会员中心补表 + 迁移
-- 说明:
--   1. 验光处置单(lc_prescription)/卡券(lc_coupon/lc_coupon_record)/售后(lc_store_repair/lc_store_refund) 已有表，复用
--   2. 积分余额复用 lc_store_member.points，仅补积分流水表 lc_points_log
--   3. lc_store_refund 补 customer_name/customer_phone 支持 C 端按手机号查售后
-- 适用: MySQL 5.7+ / 8.x
-- ============================================================

-- 1. 积分流水表
CREATE TABLE IF NOT EXISTS lc_points_log (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    member_id BIGINT NOT NULL COMMENT '会员ID(lc_store_member.id)',
    store_id BIGINT NOT NULL COMMENT '门店ID',
    change_type VARCHAR(20) NOT NULL COMMENT 'EARN/USE/EXPIRE/ADJUST',
    change_amount INT NOT NULL COMMENT '变动积分(正=增加,负=扣减)',
    balance_after INT COMMENT '变动后余额',
    biz_type VARCHAR(30) COMMENT '业务类型: order/register/checkin/manual',
    biz_id BIGINT COMMENT '关联业务ID',
    remark VARCHAR(200),
    created_at DATETIME DEFAULT CURRENT_TIMESTAMP,
    KEY idx_member_time (member_id, created_at),
    KEY idx_store_time (store_id, created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='会员积分流水';

-- 2. 售后退款表补手机号/姓名（C 端"我的售后"按手机号查询）
SET @col_exists := (SELECT COUNT(*) FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'lc_store_refund' AND COLUMN_NAME = 'customer_phone');
SET @sql := IF(@col_exists = 0,
    'ALTER TABLE lc_store_refund ADD COLUMN customer_name VARCHAR(50) DEFAULT NULL COMMENT ''申请人姓名'', ADD COLUMN customer_phone VARCHAR(20) DEFAULT NULL COMMENT ''申请人手机号''',
    'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;
