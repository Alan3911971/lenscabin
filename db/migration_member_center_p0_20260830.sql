-- ============================================================
-- MEMBER-CENTER-PLAN-002 P0 Migration
-- 产出: codex-d1  日期: 2026-08-30
-- 用途: 补齐会员中心 P0 数据库缺口
-- 安全: 所有 ALTER 用 IF NOT EXISTS 幂等；CREATE TABLE 用 IF NOT EXISTS
-- ============================================================

-- 1. lc_spectacle_order 补 38 列（物流/验光处置单/营销/支付）
ALTER TABLE lc_spectacle_order ADD COLUMN IF NOT EXISTS process_mode VARCHAR(20);
ALTER TABLE lc_spectacle_order ADD COLUMN IF NOT EXISTS delivery_mode VARCHAR(20);
ALTER TABLE lc_spectacle_order ADD COLUMN IF NOT EXISTS express_company VARCHAR(50);
ALTER TABLE lc_spectacle_order ADD COLUMN IF NOT EXISTS express_no VARCHAR(50);
ALTER TABLE lc_spectacle_order ADD COLUMN IF NOT EXISTS receiver_name VARCHAR(50);
ALTER TABLE lc_spectacle_order ADD COLUMN IF NOT EXISTS receiver_phone VARCHAR(20);
ALTER TABLE lc_spectacle_order ADD COLUMN IF NOT EXISTS receiver_address VARCHAR(500);
ALTER TABLE lc_spectacle_order ADD COLUMN IF NOT EXISTS payment_method VARCHAR(20);
ALTER TABLE lc_spectacle_order ADD COLUMN IF NOT EXISTS urgent TINYINT DEFAULT 0;
ALTER TABLE lc_spectacle_order ADD COLUMN IF NOT EXISTS pickup_code VARCHAR(20);
ALTER TABLE lc_spectacle_order ADD COLUMN IF NOT EXISTS picked_up_by VARCHAR(50);
ALTER TABLE lc_spectacle_order ADD COLUMN IF NOT EXISTS pickup_method VARCHAR(20);
ALTER TABLE lc_spectacle_order ADD COLUMN IF NOT EXISTS order_source VARCHAR(20);
ALTER TABLE lc_spectacle_order ADD COLUMN IF NOT EXISTS channel_type VARCHAR(20);
ALTER TABLE lc_spectacle_order ADD COLUMN IF NOT EXISTS blind_box_discount DECIMAL(10,2);
ALTER TABLE lc_spectacle_order ADD COLUMN IF NOT EXISTS actual_pay_amount DECIMAL(10,2);
ALTER TABLE lc_spectacle_order ADD COLUMN IF NOT EXISTS order_type VARCHAR(20);
ALTER TABLE lc_spectacle_order ADD COLUMN IF NOT EXISTS sub_order_type VARCHAR(20);
ALTER TABLE lc_spectacle_order ADD COLUMN IF NOT EXISTS channel_name VARCHAR(100);
ALTER TABLE lc_spectacle_order ADD COLUMN IF NOT EXISTS processing_status VARCHAR(20);
ALTER TABLE lc_spectacle_order ADD COLUMN IF NOT EXISTS processing_node VARCHAR(50);
ALTER TABLE lc_spectacle_order ADD COLUMN IF NOT EXISTS processor_name VARCHAR(50);
ALTER TABLE lc_spectacle_order ADD COLUMN IF NOT EXISTS left_sph DECIMAL(5,2);
ALTER TABLE lc_spectacle_order ADD COLUMN IF NOT EXISTS left_cyl DECIMAL(5,2);
ALTER TABLE lc_spectacle_order ADD COLUMN IF NOT EXISTS left_pd DECIMAL(5,2);
ALTER TABLE lc_spectacle_order ADD COLUMN IF NOT EXISTS right_sph DECIMAL(5,2);
ALTER TABLE lc_spectacle_order ADD COLUMN IF NOT EXISTS right_cyl DECIMAL(5,2);
ALTER TABLE lc_spectacle_order ADD COLUMN IF NOT EXISTS right_pd DECIMAL(5,2);
ALTER TABLE lc_spectacle_order ADD COLUMN IF NOT EXISTS lens_specs VARCHAR(500);
ALTER TABLE lc_spectacle_order ADD COLUMN IF NOT EXISTS has_prescription_service TINYINT DEFAULT 0;
ALTER TABLE lc_spectacle_order ADD COLUMN IF NOT EXISTS marketing_type VARCHAR(20);
ALTER TABLE lc_spectacle_order ADD COLUMN IF NOT EXISTS marketing_code VARCHAR(50);
ALTER TABLE lc_spectacle_order ADD COLUMN IF NOT EXISTS marketing_name VARCHAR(100);
ALTER TABLE lc_spectacle_order ADD COLUMN IF NOT EXISTS original_amount DECIMAL(10,2);
ALTER TABLE lc_spectacle_order ADD COLUMN IF NOT EXISTS discount_amount DECIMAL(10,2);
ALTER TABLE lc_spectacle_order ADD COLUMN IF NOT EXISTS group_role VARCHAR(20);
ALTER TABLE lc_spectacle_order ADD COLUMN IF NOT EXISTS group_status VARCHAR(20);
ALTER TABLE lc_spectacle_order ADD COLUMN IF NOT EXISTS fission_level VARCHAR(20);

-- 2. lc_coupon 补 7 列
ALTER TABLE lc_coupon ADD COLUMN IF NOT EXISTS coupon_no VARCHAR(50);
ALTER TABLE lc_coupon ADD COLUMN IF NOT EXISTS channel VARCHAR(20) DEFAULT 'ALL';
ALTER TABLE lc_coupon ADD COLUMN IF NOT EXISTS applicable_scope VARCHAR(20) DEFAULT 'ALL';
ALTER TABLE lc_coupon ADD COLUMN IF NOT EXISTS applicable_category VARCHAR(100);
ALTER TABLE lc_coupon ADD COLUMN IF NOT EXISTS stack_rule VARCHAR(20) DEFAULT 'EXCLUSIVE';
ALTER TABLE lc_coupon ADD COLUMN IF NOT EXISTS refund_rule VARCHAR(20) DEFAULT 'NO_RETURN';
ALTER TABLE lc_coupon ADD COLUMN IF NOT EXISTS remark TEXT;

-- 3. lc_tryon_record 补 7 列
ALTER TABLE lc_tryon_record ADD COLUMN IF NOT EXISTS customer_id BIGINT;
ALTER TABLE lc_tryon_record ADD COLUMN IF NOT EXISTS source VARCHAR(20);
ALTER TABLE lc_tryon_record ADD COLUMN IF NOT EXISTS device_sn VARCHAR(50);
ALTER TABLE lc_tryon_record ADD COLUMN IF NOT EXISTS snapshot_url VARCHAR(500);
ALTER TABLE lc_tryon_record ADD COLUMN IF NOT EXISTS result_image VARCHAR(500);
ALTER TABLE lc_tryon_record ADD COLUMN IF NOT EXISTS face_data TEXT;
ALTER TABLE lc_tryon_record ADD COLUMN IF NOT EXISTS action VARCHAR(20);

-- 4. lc_store_refund 补 5 列
ALTER TABLE lc_store_refund ADD COLUMN IF NOT EXISTS order_source VARCHAR(20);
ALTER TABLE lc_store_refund ADD COLUMN IF NOT EXISTS after_sale_type VARCHAR(20);
ALTER TABLE lc_store_refund ADD COLUMN IF NOT EXISTS warranty_status VARCHAR(20);
ALTER TABLE lc_store_refund ADD COLUMN IF NOT EXISTS old_prescription TEXT;
ALTER TABLE lc_store_refund ADD COLUMN IF NOT EXISTS new_prescription TEXT;

-- 5. lc_address 补省市区三级（ADDR-001）
ALTER TABLE lc_address ADD COLUMN IF NOT EXISTS province VARCHAR(50);
ALTER TABLE lc_address ADD COLUMN IF NOT EXISTS city VARCHAR(50);
ALTER TABLE lc_address ADD COLUMN IF NOT EXISTS district VARCHAR(50);

-- 6. 缺失整表
CREATE TABLE IF NOT EXISTS lc_order (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    order_no VARCHAR(50) NOT NULL,
    site_id BIGINT NOT NULL,
    user_id BIGINT NOT NULL,
    total_amount DECIMAL(10,2),
    status VARCHAR(20) DEFAULT 'PENDING',
    shipping_address VARCHAR(500),
    payment_method VARCHAR(20),
    created_at DATETIME DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS lc_order_item (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    order_id BIGINT NOT NULL,
    product_id BIGINT,
    product_name VARCHAR(200),
    quantity INT DEFAULT 1,
    unit_price DECIMAL(10,2),
    created_at DATETIME DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS lc_prescription_package (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    name VARCHAR(100) NOT NULL,
    created_at DATETIME DEFAULT CURRENT_TIMESTAMP
);

-- 7. P1 补列
ALTER TABLE lc_store_staff ADD COLUMN IF NOT EXISTS status VARCHAR(20) DEFAULT 'ACTIVE';
ALTER TABLE lc_store_decoration ADD COLUMN IF NOT EXISTS primary_color VARCHAR(20);
ALTER TABLE lc_store_shift ADD COLUMN IF NOT EXISTS difference DECIMAL(10,2);
