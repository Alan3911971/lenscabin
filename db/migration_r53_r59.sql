-- ============================================================
-- LensCabin 数据库迁移脚本 (第53~59轮)
-- 执行: mysql -h localhost -u lenscabin_com -p lenscabin_com < db/migration_r53_r59.sql
-- ============================================================

-- ===== 第54轮：外呼体系 =====

CREATE TABLE IF NOT EXISTS lc_voice_call_task (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    store_id BIGINT NOT NULL,
    phone VARCHAR(20) NOT NULL,
    tts_code VARCHAR(100),
    tts_params TEXT,
    scene VARCHAR(50),
    order_no VARCHAR(100),
    status VARCHAR(20) NOT NULL DEFAULT 'PENDING',
    retry_count INT NOT NULL DEFAULT 0,
    max_retries INT NOT NULL DEFAULT 3,
    base_interval INT NOT NULL DEFAULT 60,
    last_error TEXT,
    call_id VARCHAR(100),
    result_data TEXT,
    next_retry_at DATETIME,
    scheduled_at DATETIME,
    completed_at DATETIME,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    INDEX idx_task_status (status),
    INDEX idx_task_store (store_id, status),
    INDEX idx_task_phone (phone)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS lc_voice_call_blacklist (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    store_id BIGINT NOT NULL,
    phone VARCHAR(20) NOT NULL,
    reason VARCHAR(50) DEFAULT 'MANUAL',
    remark VARCHAR(500),
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    UNIQUE KEY uk_blacklist (store_id, phone),
    INDEX idx_blacklist_phone (phone)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- ===== 第56轮：收费管理 =====

CREATE TABLE IF NOT EXISTS lc_merchant_bill (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    merchant_id BIGINT NOT NULL,
    bill_year INT NOT NULL,
    bill_type VARCHAR(30) NOT NULL DEFAULT 'ANNUAL_FEE',
    amount DECIMAL(12,2) NOT NULL,
    paid_amount DECIMAL(12,2) NOT NULL DEFAULT 0.00,
    status VARCHAR(20) NOT NULL DEFAULT 'UNPAID',
    due_date DATE,
    paid_at DATETIME,
    payment_method VARCHAR(30),
    payment_voucher VARCHAR(500),
    remark VARCHAR(500),
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    INDEX idx_bill_merchant (merchant_id),
    INDEX idx_bill_status (status),
    INDEX idx_bill_year (merchant_id, bill_year)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS lc_merchant_invoice (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    bill_id BIGINT NOT NULL,
    merchant_id BIGINT NOT NULL,
    invoice_no VARCHAR(50),
    invoice_type VARCHAR(20) NOT NULL DEFAULT 'NORMAL',
    title VARCHAR(200) NOT NULL,
    tax_id VARCHAR(50),
    company_address VARCHAR(200),
    company_phone VARCHAR(50),
    bank_name VARCHAR(100),
    bank_account VARCHAR(50),
    amount DECIMAL(12,2) NOT NULL,
    tax_rate DECIMAL(5,4) DEFAULT 0.0600,
    tax_amount DECIMAL(12,2),
    status VARCHAR(20) NOT NULL DEFAULT 'PENDING',
    file_url VARCHAR(500),
    email VARCHAR(100),
    remark VARCHAR(500),
    issued_at DATETIME,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    INDEX idx_inv_bill (bill_id),
    INDEX idx_inv_merchant (merchant_id),
    INDEX idx_inv_no (invoice_no)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- ===== 第57轮：多平台分发 =====

CREATE TABLE IF NOT EXISTS lc_platform_account (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    store_id BIGINT NOT NULL,
    platform VARCHAR(30) NOT NULL,
    platform_name VARCHAR(100),
    account_name VARCHAR(100),
    avatar_url VARCHAR(500),
    app_id VARCHAR(200),
    app_secret VARCHAR(500),
    access_token VARCHAR(1000),
    refresh_token VARCHAR(500),
    token_expires_at DATETIME,
    status VARCHAR(20) DEFAULT 'ACTIVE',
    today_publish_count INT DEFAULT 0,
    daily_limit INT DEFAULT 10,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    UNIQUE KEY uk_platform (store_id, platform)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS lc_video_publish_task (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    store_id BIGINT NOT NULL,
    content_id BIGINT NOT NULL,
    content_title VARCHAR(200),
    platform VARCHAR(30) NOT NULL,
    video_url VARCHAR(1000),
    cover_url VARCHAR(500),
    description TEXT,
    hashtags VARCHAR(500),
    status VARCHAR(20) NOT NULL DEFAULT 'PENDING',
    platform_item_id VARCHAR(200),
    platform_url VARCHAR(1000),
    error_message TEXT,
    view_count INT DEFAULT 0,
    like_count INT DEFAULT 0,
    comment_count INT DEFAULT 0,
    share_count INT DEFAULT 0,
    scheduled_at DATETIME,
    published_at DATETIME,
    last_sync_at DATETIME,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    INDEX idx_pub_content (content_id),
    INDEX idx_pub_platform (platform, status)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- ===== 第58轮：种草广场 =====

CREATE TABLE IF NOT EXISTS lc_social_like (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    user_id BIGINT NOT NULL,
    target_type VARCHAR(20) NOT NULL,
    target_id BIGINT NOT NULL,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    UNIQUE KEY uk_like (user_id, target_type, target_id),
    INDEX idx_like_target (target_type, target_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS lc_social_comment (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    user_id BIGINT NOT NULL,
    user_nickname VARCHAR(50),
    user_avatar VARCHAR(500),
    target_type VARCHAR(20) NOT NULL,
    target_id BIGINT NOT NULL,
    parent_id BIGINT,
    content TEXT NOT NULL,
    status VARCHAR(20) DEFAULT 'SHOW',
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    INDEX idx_comment_target (target_type, target_id),
    INDEX idx_comment_user (user_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- ===== 第59轮：打印模板 =====

CREATE TABLE IF NOT EXISTS lc_print_template (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    store_id BIGINT NOT NULL DEFAULT 0,
    doc_type VARCHAR(30) NOT NULL,
    template_name VARCHAR(100) NOT NULL,
    description VARCHAR(500),
    page_width INT DEFAULT 210,
    page_height INT DEFAULT 297,
    css_content MEDIUMTEXT,
    html_content MEDIUMTEXT NOT NULL,
    available_variables TEXT,
    is_default TINYINT(1) DEFAULT 0,
    status VARCHAR(20) DEFAULT 'ACTIVE',
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    INDEX idx_print_store (store_id, doc_type)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- ===== 初始化默认系统配置 =====

INSERT IGNORE INTO lc_saas_config (config_key, config_value, description) VALUES
('billing.annual.fee', '5000', '商家年费默认金额(元)'),
('aliyun.accessKeyId', '', '阿里云AccessKey（外呼语音）'),
('aliyun.accessKeySecret', '', '阿里云AccessSecret'),
('aliyun.tts.voiceCode', '', '语音模板Code'),
('aliyun.tts.calledShow', '', '外呼主叫号码');

SELECT CONCAT('Migration complete. Tables created:') AS status;
SELECT COUNT(*) AS voice_call_task FROM lc_voice_call_task;
SELECT COUNT(*) AS print_templates FROM lc_print_template;
