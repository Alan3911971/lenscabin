-- LensCabin 营销中心模块 DB migration
-- 任务: EYEGLASS-MARKETING-CENTER-001
-- 时间: 2026-08-26

-- 1. 扩展 lc_coupon
ALTER TABLE lc_coupon
    ADD COLUMN IF NOT EXISTS coupon_no VARCHAR(50) AFTER store_id,
    ADD COLUMN IF NOT EXISTS channel VARCHAR(20) DEFAULT 'ALL' AFTER discount_rate,
    ADD COLUMN IF NOT EXISTS applicable_scope VARCHAR(20) DEFAULT 'ALL' AFTER channel,
    ADD COLUMN IF NOT EXISTS applicable_category VARCHAR(100) AFTER applicable_products,
    ADD COLUMN IF NOT EXISTS stack_rule VARCHAR(20) DEFAULT 'EXCLUSIVE' AFTER status,
    ADD COLUMN IF NOT EXISTS refund_rule VARCHAR(20) DEFAULT 'NO_RETURN' AFTER stack_rule,
    ADD COLUMN IF NOT EXISTS remark TEXT AFTER refund_rule,
    ADD COLUMN IF NOT EXISTS updated_at DATETIME DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP AFTER created_at;

-- 2. 扩展 lc_flash_sale
ALTER TABLE lc_flash_sale
    ADD COLUMN IF NOT EXISTS activity_no VARCHAR(50) AFTER store_id,
    ADD COLUMN IF NOT EXISTS seckill_type VARCHAR(20) DEFAULT 'GOODS' AFTER product_name,
    ADD COLUMN IF NOT EXISTS channel VARCHAR(20) DEFAULT 'ALL' AFTER seckill_type,
    ADD COLUMN IF NOT EXISTS support_custom_degree CHAR(1) DEFAULT 'N' AFTER channel,
    ADD COLUMN IF NOT EXISTS store_redeem_only CHAR(1) DEFAULT 'N' AFTER support_custom_degree,
    ADD COLUMN IF NOT EXISTS custom_degree_deadline_hours INT DEFAULT 24 AFTER store_redeem_only,
    ADD COLUMN IF NOT EXISTS remark TEXT AFTER status,
    ADD COLUMN IF NOT EXISTS updated_at DATETIME DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP AFTER created_at;

-- 3. 扩展 lc_group_buy
ALTER TABLE lc_group_buy
    ADD COLUMN IF NOT EXISTS activity_no VARCHAR(50) AFTER store_id,
    ADD COLUMN IF NOT EXISTS group_type VARCHAR(20) DEFAULT 'NORMAL' AFTER product_name,
    ADD COLUMN IF NOT EXISTS channel VARCHAR(20) DEFAULT 'ALL' AFTER group_type,
    ADD COLUMN IF NOT EXISTS activity_type VARCHAR(20) DEFAULT 'GOODS' AFTER channel,
    ADD COLUMN IF NOT EXISTS support_custom_lens CHAR(1) DEFAULT 'N' AFTER activity_type,
    ADD COLUMN IF NOT EXISTS order_count INT DEFAULT 0 AFTER formed_groups,
    ADD COLUMN IF NOT EXISTS sale_amount DECIMAL(12,2) DEFAULT 0 AFTER order_count,
    ADD COLUMN IF NOT EXISTS ladder_config TEXT AFTER sale_amount,
    ADD COLUMN IF NOT EXISTS remark TEXT AFTER status,
    ADD COLUMN IF NOT EXISTS updated_at DATETIME DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP AFTER created_at;

-- 4. 新建 lc_group_buy_instance
CREATE TABLE IF NOT EXISTS lc_group_buy_instance (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    group_buy_id BIGINT NOT NULL,
    store_id BIGINT NOT NULL,
    group_no VARCHAR(50),
    status VARCHAR(20) DEFAULT 'PENDING',
    group_type VARCHAR(20) DEFAULT 'NORMAL',
    current_count INT DEFAULT 0,
    target_count INT DEFAULT 2,
    current_price DECIMAL(10,2),
    members TEXT,
    expire_at DATETIME,
    created_at DATETIME DEFAULT CURRENT_TIMESTAMP,
    completed_at DATETIME
);

CREATE INDEX IF NOT EXISTS idx_group_buy_instance_group_buy_id ON lc_group_buy_instance(group_buy_id);
CREATE INDEX IF NOT EXISTS idx_group_buy_instance_store_id ON lc_group_buy_instance(store_id);
CREATE INDEX IF NOT EXISTS idx_group_buy_instance_status ON lc_group_buy_instance(status);
