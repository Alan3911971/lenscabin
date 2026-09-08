-- =============================================
-- LensCabin 多租户眼镜商城平台 - 数据库初始化脚本
-- =============================================

CREATE DATABASE IF NOT EXISTS lenscabin DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
USE lenscabin;

-- 站点表
CREATE TABLE IF NOT EXISTS lc_site (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    domain VARCHAR(100) NOT NULL UNIQUE COMMENT '站点域名',
    site_name VARCHAR(100) NOT NULL COMMENT '站点名称',
    description VARCHAR(500) COMMENT '站点描述',
    logo VARCHAR(255) COMMENT 'Logo URL',
    template VARCHAR(50) COMMENT '前端模板标识',
    status VARCHAR(20) NOT NULL DEFAULT 'ACTIVE' COMMENT '状态: ACTIVE/DISABLED',
    created_at DATETIME DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='租户站点';

-- 分类表
CREATE TABLE IF NOT EXISTS lc_category (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    site_id BIGINT NOT NULL COMMENT '所属站点ID',
    name VARCHAR(100) NOT NULL COMMENT '分类名称',
    description VARCHAR(500) COMMENT '分类描述',
    image_url VARCHAR(255) COMMENT '分类图片',
    parent_id BIGINT COMMENT '父分类ID',
    sort_order INT DEFAULT 0 COMMENT '排序',
    status VARCHAR(20) DEFAULT 'ACTIVE',
    created_at DATETIME DEFAULT CURRENT_TIMESTAMP,
    INDEX idx_site_id (site_id),
    INDEX idx_parent (parent_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='商品分类';

-- 产品表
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

-- 站点用户表
CREATE TABLE IF NOT EXISTS lc_site_user (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    site_id BIGINT NOT NULL,
    username VARCHAR(100) NOT NULL,
    password VARCHAR(255) NOT NULL COMMENT 'BCrypt加密',
    email VARCHAR(100),
    phone VARCHAR(20),
    avatar VARCHAR(200),
    role VARCHAR(50) DEFAULT 'USER',
    status VARCHAR(20) DEFAULT 'ACTIVE',
    created_at DATETIME DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    UNIQUE KEY uk_site_user (site_id, username)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='站点用户';

-- 站点余额表
CREATE TABLE IF NOT EXISTS lc_site_balance (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    site_id BIGINT NOT NULL UNIQUE,
    balance DECIMAL(12,2) DEFAULT 0.00 COMMENT '当前余额',
    total_recharged DECIMAL(12,2) DEFAULT 0.00 COMMENT '累计充值',
    total_consumed DECIMAL(12,2) DEFAULT 0.00 COMMENT '累计消耗',
    updated_at DATETIME DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='站点SaaS余额';

-- AI调用日志表
CREATE TABLE IF NOT EXISTS lc_ai_call_log (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    site_id BIGINT NOT NULL,
    model_name VARCHAR(100) COMMENT 'AI模型名称',
    call_type VARCHAR(50) COMMENT '调用类型: tryon/recommend/analysis',
    cost DECIMAL(10,4) NOT NULL COMMENT '调用费用',
    request_body TEXT COMMENT '请求内容',
    response_body TEXT COMMENT '响应内容',
    status VARCHAR(20) DEFAULT 'SUCCESS' COMMENT 'SUCCESS/FAILED',
    created_at DATETIME DEFAULT CURRENT_TIMESTAMP,
    INDEX idx_site_id (site_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='AI调用计费日志';
