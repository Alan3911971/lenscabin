-- ============================================================
-- LensCabin 完整数据库 Schema v1.0
-- 眼镜工厂+门店 一体化系统
-- ============================================================

-- 工厂（租户）层
CREATE TABLE IF NOT EXISTS lc_factory (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    factory_name VARCHAR(100) NOT NULL,
    contact_person VARCHAR(100),
    phone VARCHAR(20),
    domain VARCHAR(100),
    description VARCHAR(200),
    logo VARCHAR(200),
    level VARCHAR(20) DEFAULT 'B',     -- A/B/C
    status VARCHAR(20) DEFAULT 'ACTIVE',
    expired_at DATETIME,
    created_at DATETIME DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- 门店表
CREATE TABLE IF NOT EXISTS lc_store (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    factory_id BIGINT NOT NULL,
    store_name VARCHAR(100) NOT NULL,
    address VARCHAR(200),
    phone VARCHAR(20),
    logo VARCHAR(200),
    description VARCHAR(500),
    store_type VARCHAR(20),            -- SELF/SUPPLY/AGENCY
    store_level VARCHAR(20) DEFAULT 'B',
    business_hours VARCHAR(20),
    location VARCHAR(200),
    status VARCHAR(20) DEFAULT 'ACTIVE',
    contract_start DATETIME,
    contract_end DATETIME,
    created_at DATETIME DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    INDEX idx_factory (factory_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- 门店员工表
CREATE TABLE IF NOT EXISTS lc_store_staff (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    store_id BIGINT NOT NULL,
    username VARCHAR(50) NOT NULL,
    password VARCHAR(255) NOT NULL,
    real_name VARCHAR(50),
    phone VARCHAR(20),
    role VARCHAR(20),                  -- MANAGER/STAFF/OPTICIAN
    status VARCHAR(20) DEFAULT 'ACTIVE',
    created_at DATETIME DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    INDEX idx_store (store_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- 门店会员表
CREATE TABLE IF NOT EXISTS lc_store_member (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    store_id BIGINT NOT NULL,
    name VARCHAR(50),
    phone VARCHAR(20),
    wechat_openid VARCHAR(100),
    wechat_nickname VARCHAR(100),
    wechat_avatar VARCHAR(500),
    gender VARCHAR(10),
    member_level VARCHAR(20) DEFAULT 'NORMAL',
    points INT DEFAULT 0,
    tags VARCHAR(200),
    status VARCHAR(20) DEFAULT 'ACTIVE',
    last_visit_at DATETIME,
    created_at DATETIME DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    INDEX idx_store (store_id),
    INDEX idx_phone (phone)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- 镜架表（2026-09-17 已废弃: 统一使用 lc_merchant_product, type=FRAME 表示镜架）
-- 原 lc_frame 表定义已删除, 生产库 DROP TABLE lc_frame;

-- 镜片产品表
CREATE TABLE IF NOT EXISTS lc_lens_product (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    factory_id BIGINT NOT NULL,
    name VARCHAR(100) NOT NULL,
    brand VARCHAR(50),                 -- 蔡司/依视路/明月/万新
    refractive_index VARCHAR(20),      -- 1.56/1.60/1.67/1.74
    features VARCHAR(50),             -- 防蓝光,变色,渐进,偏光,抗疲劳
    supply_price DECIMAL(10,2),
    retail_price DECIMAL(10,2),
    status VARCHAR(20) DEFAULT 'ACTIVE',
    description TEXT,
    created_at DATETIME DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    INDEX idx_factory (factory_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- 商品分类表(保留改造)
CREATE TABLE IF NOT EXISTS lc_category (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    site_id BIGINT,
    name VARCHAR(100) NOT NULL,
    description VARCHAR(200),
    image_url VARCHAR(500),
    parent_id BIGINT DEFAULT NULL,
    sort_order INT DEFAULT 0,
    status VARCHAR(20) DEFAULT 'ACTIVE',
    created_at DATETIME DEFAULT CURRENT_TIMESTAMP
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- 配镜单(改造原lc_order)
CREATE TABLE IF NOT EXISTS lc_spectacle_order (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    order_no VARCHAR(50) NOT NULL UNIQUE,
    store_id BIGINT NOT NULL,
    member_id BIGINT,
    consumer_name VARCHAR(50),
    consumer_phone VARCHAR(20),
    frame_id BIGINT,
    frame_name VARCHAR(100),
    lens_id BIGINT,
    lens_name VARCHAR(100),
    prescription_id BIGINT,
    frame_price DECIMAL(10,2),
    lens_price DECIMAL(10,2),
    processing_fee DECIMAL(10,2),
    total_amount DECIMAL(10,2) NOT NULL,
    status VARCHAR(20) DEFAULT 'PENDING',
    -- PENDING/PRODUCING/SHIPPED/ARRIVED/PICKED_UP/CANCELLED/RETURNED
    payment_method VARCHAR(20),       -- WECHAT/ALIPAY/CASH
    urgent VARCHAR(20) DEFAULT 'NORMAL',
    staff_id BIGINT,
    staff_name VARCHAR(50),
    notes TEXT,
    submitted_at DATETIME,
    arrived_at DATETIME,
    picked_up_at DATETIME,
    created_at DATETIME DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    INDEX idx_store (store_id),
    INDEX idx_status (status),
    INDEX idx_order_no (order_no)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- 配镜单明细表(改造原lc_order_item)——PH1-11 旧电商清理: 实体 OrderItem 已删,本表由运维 rename 为 _deprecated_lc_order_item 保留数据,新库不再创建
CREATE TABLE IF NOT EXISTS _deprecated_lc_order_item (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    order_id BIGINT NOT NULL,
    item_type VARCHAR(50),             -- FRAME/LENS/PROCESSING
    frame_id BIGINT,
    frame_name VARCHAR(100),
    frame_image VARCHAR(500),
    lens_id BIGINT,
    lens_name VARCHAR(100),
    quantity INT DEFAULT 1,
    price DECIMAL(10,2),
    subtotal DECIMAL(10,2),
    INDEX idx_order (order_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- 验光处置单表
CREATE TABLE IF NOT EXISTS lc_prescription (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    store_id BIGINT NOT NULL,
    member_id BIGINT,
    member_name VARCHAR(50),
    member_phone VARCHAR(20),
    sph_right DECIMAL(5,2),
    sph_left DECIMAL(5,2),
    cyl_right DECIMAL(5,2),
    cyl_left DECIMAL(5,2),
    axis_right INT,
    axis_left INT,
    pd_right INT,
    pd_left INT,
    pd_total INT,
    ph_right INT,
    ph_left INT,
    add_right DECIMAL(5,2),
    add_left DECIMAL(5,2),
    prism_right DECIMAL(5,2),
    prism_base_right INT,
    prism_left DECIMAL(5,2),
    prism_base_left INT,
    va_right DECIMAL(4,2),
    va_left DECIMAL(4,2),
    presc_type VARCHAR(20) DEFAULT 'SINGLE',
    notes VARCHAR(200),
    staff_id BIGINT,
    staff_name VARCHAR(50),
    status VARCHAR(20) DEFAULT 'ACTIVE',
    created_at DATETIME DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    INDEX idx_store (store_id),
    INDEX idx_member (member_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- 门店镜架库存
CREATE TABLE IF NOT EXISTS lc_store_frame_inventory (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    store_id BIGINT NOT NULL,
    frame_id BIGINT NOT NULL,
    frame_name VARCHAR(100),
    quantity INT DEFAULT 0,
    status VARCHAR(20) DEFAULT 'ACTIVE',
    created_at DATETIME DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    UNIQUE KEY uk_store_frame (store_id, frame_id),
    INDEX idx_store (store_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- 门店火山图生图额度
CREATE TABLE IF NOT EXISTS lc_store_quota_tryon (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    store_id BIGINT NOT NULL UNIQUE,
    total_recharged INT DEFAULT 0,
    total_consumed INT DEFAULT 0,
    balance INT DEFAULT 0,
    updated_at DATETIME DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- 门店模型API额度
CREATE TABLE IF NOT EXISTS lc_store_quota_model (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    store_id BIGINT NOT NULL UNIQUE,
    total_recharged BIGINT DEFAULT 0,
    total_consumed BIGINT DEFAULT 0,
    balance BIGINT DEFAULT 0,
    updated_at DATETIME DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- 评价表(保留改造)
CREATE TABLE IF NOT EXISTS lc_review (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    site_id BIGINT,
    store_id BIGINT,
    product_id BIGINT,
    user_id BIGINT,
    user_nickname VARCHAR(100),
    rating INT,                        -- 1-5
    content TEXT,
    images VARCHAR(2000),
    status VARCHAR(20) DEFAULT 'SHOW',
    created_at DATETIME DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- 试戴记录(改造原lc_ai_call_log)
CREATE TABLE IF NOT EXISTS lc_tryon_record (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    store_id BIGINT NOT NULL,
    member_id BIGINT,
    frame_id BIGINT,
    frame_name VARCHAR(100),
    device_type VARCHAR(20),           -- CABIN(门店舱) / ONLINE(线上)
    result_image VARCHAR(500),
    face_shape VARCHAR(50),
    recommended_frames VARCHAR(500),
    liked BOOLEAN,
    converted BOOLEAN DEFAULT FALSE,
    quota_cost INT DEFAULT 1,
    created_at DATETIME DEFAULT CURRENT_TIMESTAMP,
    INDEX idx_store (store_id),
    INDEX idx_member (member_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- ============================================================
-- 门店运营表（第二期B+C）
-- ============================================================
CREATE TABLE IF NOT EXISTS lc_store_decoration (
    id BIGINT AUTO_INCREMENT PRIMARY KEY, store_id BIGINT NOT NULL,
    template_name VARCHAR(100), layout_config TEXT,
    primary_color VARCHAR(100), secondary_color VARCHAR(100), background_color VARCHAR(100),
    banner_image VARCHAR(500), logo_image VARCHAR(500), home_modules VARCHAR(500),
    status VARCHAR(20) DEFAULT 'DRAFT', published_at DATETIME,
    created_at DATETIME DEFAULT CURRENT_TIMESTAMP, updated_at DATETIME DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS lc_store_content (
    id BIGINT AUTO_INCREMENT PRIMARY KEY, store_id BIGINT NOT NULL,
    content_type VARCHAR(20), title VARCHAR(200) NOT NULL,
    content TEXT, cover_image VARCHAR(500), summary VARCHAR(200), tags VARCHAR(100),
    status VARCHAR(20) DEFAULT 'DRAFT', view_count INT DEFAULT 0, like_count INT DEFAULT 0,
    published_at DATETIME, created_at DATETIME DEFAULT CURRENT_TIMESTAMP, updated_at DATETIME DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS lc_store_promotion (
    id BIGINT AUTO_INCREMENT PRIMARY KEY, store_id BIGINT NOT NULL,
    promo_type VARCHAR(30), title VARCHAR(200) NOT NULL,
    description TEXT, cover_image VARCHAR(500),
    discount_amount DECIMAL(10,2), threshold_amount DECIMAL(10,2), seckill_price DECIMAL(10,2),
    total_quantity INT DEFAULT 0, used_quantity INT DEFAULT 0, limit_per_person INT DEFAULT 1,
    start_time DATETIME, end_time DATETIME, status VARCHAR(20) DEFAULT 'DRAFT',
    created_at DATETIME DEFAULT CURRENT_TIMESTAMP, updated_at DATETIME DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS lc_store_wechat_config (
    id BIGINT AUTO_INCREMENT PRIMARY KEY, store_id BIGINT NOT NULL UNIQUE,
    mp_app_id VARCHAR(100), mp_app_secret VARCHAR(200), mp_name VARCHAR(100), mp_qrcode VARCHAR(500), mp_menu_config VARCHAR(2000),
    mini_app_id VARCHAR(100), mini_app_secret VARCHAR(200), mini_app_name VARCHAR(100), mini_app_qrcode VARCHAR(500), mini_app_server_domain VARCHAR(1000),
    template_msg_config TEXT, auto_reply_config TEXT,
    pay_mch_id VARCHAR(100), pay_api_key VARCHAR(200), pay_api_v3_key VARCHAR(200), pay_notify_url VARCHAR(500), pay_cert_serial_no VARCHAR(200),
    alipay_app_id VARCHAR(100), alipay_private_key TEXT, alipay_public_key TEXT, alipay_notify_url VARCHAR(500),
    douyin_app_id VARCHAR(100), douyin_app_secret VARCHAR(200), douyin_app_name VARCHAR(100), douyin_app_qrcode VARCHAR(500), douyin_server_domain VARCHAR(1000),
    status VARCHAR(20) DEFAULT 'ACTIVE', created_at DATETIME DEFAULT CURRENT_TIMESTAMP, updated_at DATETIME DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS lc_store_inventory_log (
    id BIGINT AUTO_INCREMENT PRIMARY KEY, store_id BIGINT NOT NULL, frame_id BIGINT NOT NULL, frame_name VARCHAR(200),
    operation_type VARCHAR(20), quantity INT, before_quantity INT, after_quantity INT,
    remark VARCHAR(500), operator VARCHAR(50), status VARCHAR(20) DEFAULT 'ACTIVE',
    created_at DATETIME DEFAULT CURRENT_TIMESTAMP
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS lc_store_appointment (
    id BIGINT AUTO_INCREMENT PRIMARY KEY, store_id BIGINT NOT NULL,
    appointment_type VARCHAR(30), member_id BIGINT, member_name VARCHAR(50), member_phone VARCHAR(20),
    appointment_time DATETIME, remark VARCHAR(200),
    status VARCHAR(20) DEFAULT 'PENDING', canceled_reason VARCHAR(50),
    created_at DATETIME DEFAULT CURRENT_TIMESTAMP, updated_at DATETIME DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS lc_store_repair (
    id BIGINT AUTO_INCREMENT PRIMARY KEY, store_id BIGINT NOT NULL, order_id BIGINT,
    repair_type VARCHAR(50), problem_desc VARCHAR(200),
    customer_name VARCHAR(200), customer_phone VARCHAR(20),
    status VARCHAR(20) DEFAULT 'RECEIVED', solution_desc VARCHAR(200),
    repair_cost DECIMAL(10,2) DEFAULT 0, handled_by VARCHAR(50),
    completed_at DATETIME, created_at DATETIME DEFAULT CURRENT_TIMESTAMP, updated_at DATETIME DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS lc_store_refund (
    id BIGINT AUTO_INCREMENT PRIMARY KEY, store_id BIGINT NOT NULL, order_id BIGINT,
    refund_type VARCHAR(20), reason VARCHAR(200), refund_amount DECIMAL(10,2),
    status VARCHAR(20) DEFAULT 'SUBMITTED', reject_reason VARCHAR(200), handled_by VARCHAR(50),
    created_at DATETIME DEFAULT CURRENT_TIMESTAMP, updated_at DATETIME DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS lc_store_shift (
    id BIGINT AUTO_INCREMENT PRIMARY KEY, store_id BIGINT NOT NULL,
    staff_name VARCHAR(50), shift_type VARCHAR(20),
    cash_counted DECIMAL(12,2), pos_total DECIMAL(12,2), differship DECIMAL(12,2),
    order_count INT DEFAULT 0, appointment_count INT DEFAULT 0, repair_count INT DEFAULT 0,
    handover_note VARCHAR(500), shift_time DATETIME DEFAULT CURRENT_TIMESTAMP,
    status VARCHAR(20) DEFAULT 'ACTIVE', created_at DATETIME DEFAULT CURRENT_TIMESTAMP
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS lc_store_followup (
    id BIGINT AUTO_INCREMENT PRIMARY KEY, store_id BIGINT NOT NULL, order_id BIGINT,
    customer_name VARCHAR(50), customer_phone VARCHAR(20),
    followup_type VARCHAR(30), scheduled_at DATETIME, executed_at DATETIME,
    result VARCHAR(200), satisfaction VARCHAR(50),
    status VARCHAR(20) DEFAULT 'PENDING', executed_by VARCHAR(50), created_at DATETIME DEFAULT CURRENT_TIMESTAMP
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS lc_store_notification (
    id BIGINT AUTO_INCREMENT PRIMARY KEY, store_id BIGINT NOT NULL,
    notify_type VARCHAR(30), title VARCHAR(200) NOT NULL, content TEXT, target_url VARCHAR(200),
    is_read BOOLEAN DEFAULT FALSE, target_user VARCHAR(50),
    status VARCHAR(20) DEFAULT 'ACTIVE', created_at DATETIME DEFAULT CURRENT_TIMESTAMP
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- ============================================================
-- 试镜舱+消费者表（第三期）
-- ============================================================
CREATE TABLE IF NOT EXISTS lc_tryon_device (
    id BIGINT AUTO_INCREMENT PRIMARY KEY, store_id BIGINT NOT NULL,
    device_sn VARCHAR(50) UNIQUE, device_key VARCHAR(50),
    device_name VARCHAR(100), model VARCHAR(50),
    hardware_version VARCHAR(50), software_version VARCHAR(50),
    location VARCHAR(200), status VARCHAR(20) DEFAULT 'OFFLINE',
    qrcode VARCHAR(500), config_json VARCHAR(2000),
    total_tryon_count INT DEFAULT 0, last_heartbeat DATETIME,
    registered_at DATETIME, created_at DATETIME DEFAULT CURRENT_TIMESTAMP, updated_at DATETIME DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS lc_customer_profile (
    id BIGINT AUTO_INCREMENT PRIMARY KEY, store_id BIGINT,
    union_id VARCHAR(100) UNIQUE, openid VARCHAR(100), mini_openid VARCHAR(100),
    nickname VARCHAR(100), avatar VARCHAR(500), phone VARCHAR(20), real_name VARCHAR(50),
    gender VARCHAR(10), birthday VARCHAR(50),
    member_level VARCHAR(20) DEFAULT 'NORMAL', points INT DEFAULT 0, tags VARCHAR(200),
    face_data TEXT, tryon_preference VARCHAR(200),
    total_tryon_count INT DEFAULT 0, total_orders INT DEFAULT 0, total_spent DECIMAL(12,2) DEFAULT 0,
    last_tryon_at DATETIME, last_order_at DATETIME, last_visit_at DATETIME,
    created_at DATETIME DEFAULT CURRENT_TIMESTAMP, updated_at DATETIME DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS lc_store_online_shop (
    id BIGINT AUTO_INCREMENT PRIMARY KEY, store_id BIGINT NOT NULL UNIQUE,
    shop_name VARCHAR(100), shop_logo VARCHAR(500), banner_images VARCHAR(2000),
    product_ids TEXT, delivery_type VARCHAR(50), free_shipping_threshold DECIMAL(10,2),
    status VARCHAR(20) DEFAULT 'OPEN', custom_css TEXT,
    created_at DATETIME DEFAULT CURRENT_TIMESTAMP, updated_at DATETIME DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- ============================================================
-- Agent体系表（第五期）
-- ============================================================
CREATE TABLE IF NOT EXISTS lc_agent_task (
    id BIGINT AUTO_INCREMENT PRIMARY KEY, store_id BIGINT NOT NULL,
    agent_type VARCHAR(50) NOT NULL, title VARCHAR(200),
    input_content TEXT, output_content TEXT,
    status VARCHAR(50) DEFAULT 'QUEUED', tokens_used BIGINT DEFAULT 0,
    error_message VARCHAR(500), triggered_by VARCHAR(50),
    started_at DATETIME, completed_at DATETIME, created_at DATETIME DEFAULT CURRENT_TIMESTAMP
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- ============================================================
-- SaaS平台表（第六期）
-- ============================================================
CREATE TABLE IF NOT EXISTS lc_sys_log (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    username VARCHAR(50), module VARCHAR(50), operation VARCHAR(50),
    detail TEXT, ip_address VARCHAR(50), result VARCHAR(20) DEFAULT 'SUCCESS',
    created_at DATETIME DEFAULT CURRENT_TIMESTAMP
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS lc_saas_config (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    config_key VARCHAR(100), config_value TEXT, description VARCHAR(200),
    updated_at DATETIME DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- ============================================================
-- 消费者端表（站点/商品/用户/订单/地址/购物车）
-- 注意: 额度体系表在 schema-quota.sql 中定义
-- ============================================================
CREATE TABLE IF NOT EXISTS lc_site (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    domain VARCHAR(100) NOT NULL UNIQUE COMMENT '站点域名',
    site_name VARCHAR(100) NOT NULL COMMENT '站点名称',
    description VARCHAR(500) COMMENT '站点描述',
    logo VARCHAR(255) COMMENT 'Logo URL',
    template VARCHAR(50) COMMENT '前端模板标识',
    store_id BIGINT DEFAULT 0 COMMENT '关联门店ID(0=未关联)',
    factory_id BIGINT COMMENT '关联工厂ID',
    status VARCHAR(20) NOT NULL DEFAULT 'ACTIVE' COMMENT '状态: ACTIVE/DISABLED',
    created_at DATETIME DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    INDEX idx_domain (domain)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='租户站点';

CREATE TABLE IF NOT EXISTS lc_product (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    site_id BIGINT NOT NULL COMMENT '所属站点ID',
    category_id BIGINT NOT NULL COMMENT '分类ID',
    name VARCHAR(200) NOT NULL COMMENT '产品名称',
    description TEXT COMMENT '产品描述',
    main_image VARCHAR(500) COMMENT '主图URL',
    images VARCHAR(2000) COMMENT '多图JSON数组',
    price DECIMAL(10,2) NOT NULL COMMENT '售价',
    original_price DECIMAL(10,2) COMMENT '原价',
    frame_material VARCHAR(50) COMMENT '镜框材质',
    frame_color VARCHAR(50) COMMENT '镜框颜色',
    frame_shape VARCHAR(50) COMMENT '镜框形状',
    brand VARCHAR(100) COMMENT '品牌',
    stock INT DEFAULT 0 COMMENT '库存',
    sales_count INT DEFAULT 0 COMMENT '销量',
    status VARCHAR(20) DEFAULT 'ACTIVE' COMMENT 'ACTIVE/INACTIVE/OUT_OF_STOCK',
    ai_tryon TINYINT(1) DEFAULT 0 COMMENT '支持AI试戴',
    created_at DATETIME DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    INDEX idx_site_cat (site_id, category_id),
    INDEX idx_site_status (site_id, status),
    FULLTEXT INDEX ft_search (name, description)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='商品';

CREATE TABLE IF NOT EXISTS lc_site_user (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    site_id BIGINT NOT NULL COMMENT '所属站点ID',
    username VARCHAR(100) NOT NULL COMMENT '用户名',
    password VARCHAR(255) NOT NULL COMMENT 'BCrypt加密',
    email VARCHAR(100) COMMENT '邮箱',
    phone VARCHAR(20) COMMENT '手机号',
    avatar VARCHAR(200) COMMENT '头像',
    role VARCHAR(50) DEFAULT 'USER' COMMENT '角色: USER/ADMIN',
    status VARCHAR(20) DEFAULT 'ACTIVE' COMMENT 'ACTIVE/DISABLED',
    created_at DATETIME DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    UNIQUE KEY uk_site_user (site_id, username),
    INDEX idx_site (site_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='站点用户';

CREATE TABLE IF NOT EXISTS lc_site_balance (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    site_id BIGINT NOT NULL UNIQUE COMMENT '站点ID',
    balance DECIMAL(12,2) DEFAULT 0.00 COMMENT '当前余额',
    total_recharged DECIMAL(12,2) DEFAULT 0.00 COMMENT '累计充值',
    total_consumed DECIMAL(12,2) DEFAULT 0.00 COMMENT '累计消耗',
    updated_at DATETIME DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    INDEX idx_site (site_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='站点SaaS余额';

CREATE TABLE IF NOT EXISTS lc_ai_call_log (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    site_id BIGINT NOT NULL COMMENT '站点ID',
    model_name VARCHAR(100) COMMENT 'AI模型名称',
    call_type VARCHAR(50) COMMENT '调用类型: tryon/recommend/analysis',
    cost DECIMAL(10,4) NOT NULL COMMENT '调用费用',
    request_body TEXT COMMENT '请求内容',
    response_body TEXT COMMENT '响应内容',
    status VARCHAR(20) DEFAULT 'SUCCESS' COMMENT 'SUCCESS/FAILED',
    created_at DATETIME DEFAULT CURRENT_TIMESTAMP,
    INDEX idx_site (site_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='AI调用计费日志';

CREATE TABLE IF NOT EXISTS lc_address (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    site_id BIGINT NOT NULL COMMENT '站点ID',
    user_id BIGINT NOT NULL COMMENT '用户ID',
    consignee VARCHAR(100) NOT NULL COMMENT '收货人',
    phone VARCHAR(20) NOT NULL COMMENT '联系电话',
    address VARCHAR(500) NOT NULL COMMENT '详细地址',
    region VARCHAR(100) COMMENT '地区',
    is_default TINYINT(1) DEFAULT 0 COMMENT '是否默认',
    status VARCHAR(20) DEFAULT 'ACTIVE' COMMENT 'ACTIVE/DISABLED',
    created_at DATETIME DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    INDEX idx_user (site_id, user_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='收货地址';

-- ============================================================
-- 额度体系表（第二期A）
-- ============================================================
CREATE TABLE IF NOT EXISTS lc_wholesale_quota_tryon (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    factory_id BIGINT NOT NULL UNIQUE,
    total_purchased INT DEFAULT 0,
    total_distributed INT DEFAULT 0,
    balance INT DEFAULT 0,
    updated_at DATETIME DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    INDEX idx_factory (factory_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='工厂级火山图生图额度（批发维度）';

CREATE TABLE IF NOT EXISTS lc_wholesale_quota_model (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    factory_id BIGINT NOT NULL UNIQUE,
    total_purchased BIGINT DEFAULT 0,
    total_distributed BIGINT DEFAULT 0,
    balance BIGINT DEFAULT 0,
    updated_at DATETIME DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    INDEX idx_factory (factory_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='工厂级模型API额度（批发维度）';

CREATE TABLE IF NOT EXISTS lc_quota_purchase (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    factory_id BIGINT NOT NULL,
    quota_type VARCHAR(20) NOT NULL COMMENT 'TRYON/MODEL',
    tryon_amount INT DEFAULT 0 COMMENT '火山次数',
    model_amount BIGINT DEFAULT 0 COMMENT 'Token数',
    unit_price DECIMAL(10,4) NOT NULL COMMENT '单价',
    total_amount DECIMAL(12,2) NOT NULL COMMENT '总价',
    payment_status VARCHAR(50) DEFAULT 'PAID',
    remark VARCHAR(200),
    operator VARCHAR(50),
    created_at DATETIME DEFAULT CURRENT_TIMESTAMP,
    INDEX idx_factory (factory_id),
    INDEX idx_type (quota_type)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='采购记录（SaaS->工厂）';

CREATE TABLE IF NOT EXISTS lc_quota_consumption (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    store_id BIGINT NOT NULL,
    factory_id BIGINT,
    quota_type VARCHAR(20) NOT NULL COMMENT 'TRYON/MODEL',
    agent_type VARCHAR(50) COMMENT 'Agent类型',
    tryon_count INT DEFAULT 1 COMMENT '火山消耗次数',
    model_tokens BIGINT DEFAULT 0 COMMENT '模型消耗token数',
    remark VARCHAR(500),
    source VARCHAR(50) COMMENT 'STORE_TRYON/ONLINE_TRYON/AGENT',
    ref_id BIGINT COMMENT '关联业务ID',
    created_at DATETIME DEFAULT CURRENT_TIMESTAMP,
    INDEX idx_store (store_id),
    INDEX idx_factory (factory_id),
    INDEX idx_time (created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='额度消耗流水';
-- 收藏夹
CREATE TABLE IF NOT EXISTS lc_favorite (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    site_id BIGINT NOT NULL DEFAULT 1,
    user_id BIGINT NOT NULL,
    product_id BIGINT NOT NULL,
    product_name VARCHAR(255),
    product_image VARCHAR(500),
    product_price DECIMAL(10,2),
    created_at DATETIME DEFAULT CURRENT_TIMESTAMP,
    UNIQUE KEY uk_fav (user_id, product_id),
    INDEX idx_user (user_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;


-- ============================================================
-- Phase 1: 导购管理
-- ============================================================
CREATE TABLE IF NOT EXISTS lc_guide_profile (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    store_id BIGINT NOT NULL,
    staff_id BIGINT NOT NULL,
    tryon_device_id BIGINT,
    guide_type VARCHAR(20) DEFAULT 'GUIDE',
    status VARCHAR(20) DEFAULT 'ACTIVE',
    can_change_price BOOLEAN DEFAULT FALSE,
    can_view_inventory BOOLEAN DEFAULT TRUE,
    can_operate_device BOOLEAN DEFAULT FALSE,
    total_sales DECIMAL(12,2) DEFAULT 0,
    total_orders INT DEFAULT 0,
    tryon_conversion_rate DECIMAL(5,2) DEFAULT 0,
    notes TEXT,
    created_at DATETIME DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME DEFAULT CURRENT_TIMESTAMP
);

-- Phase 2: SpectacleOrder 扩展字段
ALTER TABLE lc_spectacle_order ADD COLUMN IF NOT EXISTS order_source VARCHAR(20);
ALTER TABLE lc_spectacle_order ADD COLUMN IF NOT EXISTS guide_id BIGINT;
ALTER TABLE lc_spectacle_order ADD COLUMN IF NOT EXISTS tryon_record_id BIGINT;
ALTER TABLE lc_spectacle_order ADD COLUMN IF NOT EXISTS channel_type VARCHAR(20);
ALTER TABLE lc_spectacle_order ADD COLUMN IF NOT EXISTS blind_box_id BIGINT;
ALTER TABLE lc_spectacle_order ADD COLUMN IF NOT EXISTS blind_box_discount DECIMAL(10,2);
ALTER TABLE lc_spectacle_order ADD COLUMN IF NOT EXISTS actual_pay_amount DECIMAL(10,2);
ALTER TABLE lc_spectacle_order ADD COLUMN IF NOT EXISTS pay_time DATETIME;

-- Phase 2: StoreStaff 扩展字段
ALTER TABLE lc_store_staff ADD COLUMN IF NOT EXISTS guide_profile_id BIGINT;

-- Phase 2: TryonRecord 扩展字段
ALTER TABLE lc_tryon_record ADD COLUMN IF NOT EXISTS guide_id BIGINT;

-- Phase 2: TryonDevice 扩展字段
ALTER TABLE lc_tryon_device ADD COLUMN IF NOT EXISTS guide_id BIGINT;

-- ============================================================
-- Phase 3: 盲盒系统
-- ============================================================
CREATE TABLE IF NOT EXISTS lc_blind_box (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    store_id BIGINT NOT NULL,
    title VARCHAR(200) NOT NULL,
    description TEXT,
    cover_image VARCHAR(500),
    status VARCHAR(20) DEFAULT 'DRAFT',
    start_time DATETIME,
    end_time DATETIME,
    min_order_amount DECIMAL(10,2) DEFAULT 0,
    max_open_per_person INT DEFAULT 1,
    created_at DATETIME DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS lc_blind_box_prize (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    blind_box_id BIGINT NOT NULL,
    prize_type VARCHAR(30) NOT NULL,
    prize_name VARCHAR(200) NOT NULL,
    prize_value DECIMAL(10,2) DEFAULT 0,
    discount_rate DECIMAL(5,2),
    total_quantity INT DEFAULT 0,
    used_quantity INT DEFAULT 0,
    probability DECIMAL(8,4),
    daily_amount INT DEFAULT 0,
    total_days INT DEFAULT 0,
    status VARCHAR(20) DEFAULT 'ACTIVE',
    physical_product_id BIGINT,
    created_at DATETIME DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS lc_blind_box_record (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    blind_box_id BIGINT NOT NULL,
    prize_id BIGINT,
    member_id BIGINT NOT NULL,
    store_id BIGINT NOT NULL,
    order_id BIGINT,
    prize_type VARCHAR(30),
    prize_name VARCHAR(200),
    prize_value DECIMAL(10,2) DEFAULT 0,
    discount_rate DECIMAL(5,2),
    status VARCHAR(20) DEFAULT 'PENDING',
    consumed_amount DECIMAL(10,2) DEFAULT 0,
    claimed_at DATETIME,
    expired_at DATETIME,
    created_at DATETIME DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS lc_member_wallet (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    member_id BIGINT NOT NULL UNIQUE,
    store_id BIGINT NOT NULL,
    cash_balance DECIMAL(12,2) DEFAULT 0,
    bonus_balance DECIMAL(12,2) DEFAULT 0,
    frozen_balance DECIMAL(12,2) DEFAULT 0,
    created_at DATETIME DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS lc_wallet_transaction (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    wallet_id BIGINT NOT NULL,
    tx_type VARCHAR(30) NOT NULL,
    amount DECIMAL(12,2) NOT NULL,
    balance_after DECIMAL(12,2),
    account_type VARCHAR(20),
    source_order_id BIGINT,
    remark TEXT,
    created_at DATETIME DEFAULT CURRENT_TIMESTAMP
);


-- ============================================================
-- 营销中心
-- ============================================================
CREATE TABLE IF NOT EXISTS lc_coupon (
    id BIGINT AUTO_INCREMENT PRIMARY KEY, store_id BIGINT NOT NULL, title VARCHAR(200) NOT NULL,
    coupon_type VARCHAR(20), discount_amount DECIMAL(10,2), threshold_amount DECIMAL(10,2),
    discount_rate DECIMAL(5,2), total_quantity INT DEFAULT 0, issued_quantity INT DEFAULT 0,
    used_quantity INT DEFAULT 0, limit_per_person INT DEFAULT 1, start_time DATETIME, end_time DATETIME,
    status VARCHAR(20) DEFAULT 'DRAFT', applicable_products VARCHAR(500),
    created_at DATETIME DEFAULT CURRENT_TIMESTAMP, updated_at DATETIME DEFAULT CURRENT_TIMESTAMP);
CREATE TABLE IF NOT EXISTS lc_coupon_record (id BIGINT AUTO_INCREMENT PRIMARY KEY, coupon_id BIGINT NOT NULL, member_id BIGINT NOT NULL, store_id BIGINT NOT NULL, order_id BIGINT, status VARCHAR(20) DEFAULT 'AVAILABLE', used_amount DECIMAL(10,2), used_at DATETIME, claimed_at DATETIME DEFAULT CURRENT_TIMESTAMP);
CREATE TABLE IF NOT EXISTS lc_flash_sale (id BIGINT AUTO_INCREMENT PRIMARY KEY, store_id BIGINT NOT NULL, product_id BIGINT NOT NULL, product_name VARCHAR(200), original_price DECIMAL(10,2), seckill_price DECIMAL(10,2) NOT NULL, total_stock INT DEFAULT 0, locked_stock INT DEFAULT 0, sold_stock INT DEFAULT 0, limit_per_person INT DEFAULT 1, start_time DATETIME, end_time DATETIME, status VARCHAR(20) DEFAULT 'DRAFT', created_at DATETIME DEFAULT CURRENT_TIMESTAMP);
CREATE TABLE IF NOT EXISTS lc_group_buy (id BIGINT AUTO_INCREMENT PRIMARY KEY, store_id BIGINT NOT NULL, product_id BIGINT NOT NULL, product_name VARCHAR(200), original_price DECIMAL(10,2), group_price DECIMAL(10,2), group_size INT DEFAULT 2, max_groups INT DEFAULT 0, formed_groups INT DEFAULT 0, start_time DATETIME, end_time DATETIME, status VARCHAR(20) DEFAULT 'DRAFT', created_at DATETIME DEFAULT CURRENT_TIMESTAMP);
CREATE TABLE IF NOT EXISTS lc_group_buy_order (id BIGINT AUTO_INCREMENT PRIMARY KEY, group_buy_id BIGINT NOT NULL, order_id BIGINT NOT NULL, member_id BIGINT NOT NULL, store_id BIGINT NOT NULL, group_id VARCHAR(50), is_leader BOOLEAN DEFAULT FALSE, status VARCHAR(20) DEFAULT 'PENDING', created_at DATETIME DEFAULT CURRENT_TIMESTAMP);
CREATE TABLE IF NOT EXISTS lc_fission_plan (id BIGINT AUTO_INCREMENT PRIMARY KEY, store_id BIGINT NOT NULL, title VARCHAR(200) NOT NULL, reward_type VARCHAR(20), reward_value DECIMAL(10,2), max_levels INT DEFAULT 3, level1_rate DECIMAL(5,2), level2_rate DECIMAL(5,2), level3_rate DECIMAL(5,2), status VARCHAR(20) DEFAULT 'ACTIVE', created_at DATETIME DEFAULT CURRENT_TIMESTAMP);
CREATE TABLE IF NOT EXISTS lc_fission_relation (id BIGINT AUTO_INCREMENT PRIMARY KEY, promoter_id BIGINT NOT NULL, invitee_id BIGINT NOT NULL, store_id BIGINT NOT NULL, level INT DEFAULT 1, created_at DATETIME DEFAULT CURRENT_TIMESTAMP);
CREATE TABLE IF NOT EXISTS lc_fission_reward (id BIGINT AUTO_INCREMENT PRIMARY KEY, plan_id BIGINT NOT NULL, promoter_id BIGINT NOT NULL, order_id BIGINT, reward_amount DECIMAL(10,2), level INT DEFAULT 1, status VARCHAR(20) DEFAULT 'PENDING', created_at DATETIME DEFAULT CURRENT_TIMESTAMP);

-- 店铺装修
CREATE TABLE IF NOT EXISTS lc_shop_template (id BIGINT AUTO_INCREMENT PRIMARY KEY, store_id BIGINT NOT NULL, name VARCHAR(200) NOT NULL, template_type VARCHAR(20), html_content TEXT, preview_image VARCHAR(500), status VARCHAR(20) DEFAULT 'DRAFT', created_at DATETIME DEFAULT CURRENT_TIMESTAMP);
CREATE TABLE IF NOT EXISTS lc_image_asset (id BIGINT AUTO_INCREMENT PRIMARY KEY, store_id BIGINT NOT NULL, file_path VARCHAR(500) NOT NULL, file_name VARCHAR(100), category VARCHAR(50), file_size BIGINT, created_at DATETIME DEFAULT CURRENT_TIMESTAMP);
-- 内容
CREATE TABLE IF NOT EXISTS lc_content_item (id BIGINT AUTO_INCREMENT PRIMARY KEY, store_id BIGINT NOT NULL, title VARCHAR(200), content TEXT, content_type VARCHAR(20), status VARCHAR(20) DEFAULT 'DRAFT', video_url VARCHAR(500), cover_image VARCHAR(500), agent_task_id BIGINT, created_at DATETIME DEFAULT CURRENT_TIMESTAMP, published_at DATETIME);
-- 马维斯
CREATE TABLE IF NOT EXISTS lc_agent_workflow (id BIGINT AUTO_INCREMENT PRIMARY KEY, store_id BIGINT NOT NULL, workflow_name VARCHAR(200) NOT NULL, workflow_type VARCHAR(20), status VARCHAR(20) DEFAULT 'RUNNING', current_step INT DEFAULT 0, total_steps INT DEFAULT 8, step_details TEXT, agent_task_id BIGINT, created_at DATETIME DEFAULT CURRENT_TIMESTAMP, completed_at DATETIME);
-- 物流
CREATE TABLE IF NOT EXISTS lc_shipping_zone (id BIGINT AUTO_INCREMENT PRIMARY KEY, store_id BIGINT NOT NULL, zone_name VARCHAR(200) NOT NULL, regions VARCHAR(500), base_fee DECIMAL(10,2), per_kg_fee DECIMAL(10,2), free_threshold DECIMAL(10,2), estimated_days INT DEFAULT 3, status VARCHAR(20) DEFAULT 'ACTIVE');
-- 交易管理增强
ALTER TABLE lc_spectacle_order ADD COLUMN IF NOT EXISTS order_type VARCHAR(20);
-- 二级库存
CREATE TABLE IF NOT EXISTS lc_purchase_order (id BIGINT AUTO_INCREMENT PRIMARY KEY, store_id BIGINT NOT NULL, order_no VARCHAR(50), supplier_name VARCHAR(200), status VARCHAR(20) DEFAULT 'PENDING', total_amount DECIMAL(12,2), items TEXT, created_at DATETIME DEFAULT CURRENT_TIMESTAMP, updated_at DATETIME DEFAULT CURRENT_TIMESTAMP);
CREATE TABLE IF NOT EXISTS lc_transfer_order (id BIGINT AUTO_INCREMENT PRIMARY KEY, from_store_id BIGINT NOT NULL, to_store_id BIGINT NOT NULL, order_no VARCHAR(50), transfer_type VARCHAR(20), status VARCHAR(20) DEFAULT 'PENDING', items TEXT, created_at DATETIME DEFAULT CURRENT_TIMESTAMP);
CREATE TABLE IF NOT EXISTS lc_stocktake (id BIGINT AUTO_INCREMENT PRIMARY KEY, store_id BIGINT NOT NULL, stocktake_no VARCHAR(50), stocktake_type VARCHAR(20), status VARCHAR(20) DEFAULT 'DRAFT', items TEXT, notes TEXT, staff_id BIGINT, staff_name VARCHAR(100), created_at DATETIME DEFAULT CURRENT_TIMESTAMP, completed_at DATETIME);
-- 财务
CREATE TABLE IF NOT EXISTS lc_settlement (id BIGINT AUTO_INCREMENT PRIMARY KEY, store_id BIGINT NOT NULL, factory_id BIGINT, settlement_no VARCHAR(50), settlement_type VARCHAR(20), total_amount DECIMAL(12,2), paid_amount DECIMAL(12,2), status VARCHAR(20) DEFAULT 'PENDING', period VARCHAR(20), created_at DATETIME DEFAULT CURRENT_TIMESTAMP, paid_at DATETIME);
CREATE TABLE IF NOT EXISTS lc_withdrawal (id BIGINT AUTO_INCREMENT PRIMARY KEY, store_id BIGINT NOT NULL, applicant_id BIGINT, amount DECIMAL(12,2), status VARCHAR(20) DEFAULT 'PENDING', bank_account VARCHAR(200), reject_reason VARCHAR(200), created_at DATETIME DEFAULT CURRENT_TIMESTAMP, paid_at DATETIME);
CREATE TABLE IF NOT EXISTS lc_commission (id BIGINT AUTO_INCREMENT PRIMARY KEY, store_id BIGINT NOT NULL, guide_id BIGINT NOT NULL, order_id BIGINT, order_amount DECIMAL(10,2), commission_rate DECIMAL(10,2), commission_amount DECIMAL(10,2), status VARCHAR(20) DEFAULT 'PENDING', period VARCHAR(20), created_at DATETIME DEFAULT CURRENT_TIMESTAMP);
-- 商家统一商品表（方案A: 单表 + type 字段区分商品类别）
-- 类型: FRAME(镜架) LENS(镜片) SUNGLASSES(墨镜/太阳镜) KIDS(儿童镜) SPORTS(运动镜) READING(老花镜) OTHER(其他)
CREATE TABLE IF NOT EXISTS lc_merchant_product (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    factory_id BIGINT NOT NULL COMMENT '所属商家',
    type VARCHAR(20) NOT NULL DEFAULT 'FRAME' COMMENT '商品类型: FRAME/LENS/SUNGLASSES/KIDS/SPORTS/READING/OTHER',
    name VARCHAR(200) NOT NULL COMMENT '商品名称',
    brand VARCHAR(100) COMMENT '品牌',
    supply_price DECIMAL(10,2) COMMENT '供货价(商家给门店)',
    retail_price DECIMAL(10,2) COMMENT '建议零售价',
    stock INT DEFAULT 0 COMMENT '商家总仓库存',
    status VARCHAR(20) DEFAULT 'ACTIVE' COMMENT 'ACTIVE/INACTIVE',
    description TEXT COMMENT '描述',
    spec_json TEXT COMMENT '类型特有属性JSON: material/color/shape/refractiveIndex/features等',
    main_image VARCHAR(500) COMMENT '主图',
    images VARCHAR(2000) COMMENT '多图JSON数组',
    created_at DATETIME DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    INDEX idx_factory (factory_id),
    INDEX idx_factory_type (factory_id, type)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='商家统一商品表';

-- 审计日志表 (2026-08-03)
-- 用途：记录所有关键操作（登录、下单、支付、改密码、增删改等）
-- 字段规范：时间/用户/账号/IP/操作/资源/结果/失败原因（脱敏）
-- 注意：严禁记录密码/密钥/完整手机号/身份证/银行卡
CREATE TABLE IF NOT EXISTS lc_audit_log (
    id              BIGINT AUTO_INCREMENT PRIMARY KEY,
    create_time     DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '操作时间',
    user_id         BIGINT COMMENT '操作用户ID（内部）',
    username        VARCHAR(64) COMMENT '操作用户名（脱敏）',
    ip              VARCHAR(45) COMMENT '客户端IP',
    module          VARCHAR(32) NOT NULL COMMENT '模块: MERCHANT/SAAS/SITE',
    action          VARCHAR(64) NOT NULL COMMENT '操作: user.login/order.create/payment.refund...',
    resource_type   VARCHAR(32) COMMENT '资源类型: order/product/store',
    resource_id     VARCHAR(64) COMMENT '资源ID',
    result          VARCHAR(16) NOT NULL COMMENT 'SUCCESS/FAIL',
    reason          VARCHAR(255) COMMENT '失败原因（脱敏）',
    user_agent      VARCHAR(255) COMMENT '浏览器UA',
    duration_ms     INT COMMENT '耗时(毫秒)',
    extra_json      TEXT COMMENT '扩展字段JSON（脱敏后）',
    INDEX idx_user_time (user_id, create_time),
    INDEX idx_module_action (module, action, create_time),
    INDEX idx_resource (resource_type, resource_id),
    INDEX idx_result_time (result, create_time)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='审计日志表';

-- 登录失败计数表（防刷审计用）
CREATE TABLE IF NOT EXISTS lc_login_fail (
    id              BIGINT AUTO_INCREMENT PRIMARY KEY,
    create_time     DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    username        VARCHAR(64) NOT NULL COMMENT '登录账号（脱敏）',
    ip              VARCHAR(45) NOT NULL,
    fail_count      INT NOT NULL DEFAULT 1,
    last_try_time   DATETIME NOT NULL,
    locked_until    DATETIME COMMENT '锁定截止时间',
    INDEX idx_user (username),
    INDEX idx_ip (ip)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='登录失败审计';

-- ===== PROC-10: 采购出库物流字段 + 付款流水表 (2026-08-04) =====
ALTER TABLE lc_purchase_order ADD COLUMN IF NOT EXISTS logistics_company VARCHAR(50) COMMENT '物流公司: SF(顺丰)/YT(圆通)/ZT(中通)/DB(德邦)/PICKUP(门店自提)';
ALTER TABLE lc_purchase_order ADD COLUMN IF NOT EXISTS tracking_no VARCHAR(100) COMMENT '快递单号';

CREATE TABLE IF NOT EXISTS lc_purchase_payment (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    purchase_order_id BIGINT NOT NULL COMMENT '关联采购单 lc_purchase_order.id',
    order_no VARCHAR(50) COMMENT '采购单号(冗余)',
    store_id BIGINT NOT NULL COMMENT '门店ID',
    pay_amount DECIMAL(12,2) COMMENT '本次支付金额',
    settlement_type VARCHAR(20) COMMENT 'MONTHLY/QUARTERLY/CASH/WEEKLY',
    payment_status VARCHAR(20) COMMENT '本次支付后状态: UNPAID/INSTALLMENT/FULL',
    method VARCHAR(20) COMMENT '支付方式: CASH/BANK/ALIPAY/WECHAT',
    operator VARCHAR(50) COMMENT '操作人',
    remark VARCHAR(200) COMMENT '备注',
    created_at DATETIME DEFAULT CURRENT_TIMESTAMP COMMENT '支付时间',
    INDEX idx_po (purchase_order_id),
    INDEX idx_store (store_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='门店采购付款流水(PROC-10)';
-- ============================================================
-- 客服系统 (2026-09-29)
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

