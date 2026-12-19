-- ============================================================
-- 额度体系新增表（第二期A）
-- 注意: 以下4张表已合并至 schema-mysql.sql
-- 本文件仅保留作为参考，导入 schema-mysql.sql 即可，无需再执行本文件
-- ============================================================

-- 工厂级火山图生图额度（批发维度）
CREATE TABLE IF NOT EXISTS lc_wholesale_quota_tryon (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    factory_id BIGINT NOT NULL UNIQUE,
    total_purchased INT DEFAULT 0,
    total_distributed INT DEFAULT 0,
    balance INT DEFAULT 0,
    updated_at DATETIME DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    INDEX idx_factory (factory_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- 工厂级模型API额度（批发维度，按token）
CREATE TABLE IF NOT EXISTS lc_wholesale_quota_model (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    factory_id BIGINT NOT NULL UNIQUE,
    total_purchased BIGINT DEFAULT 0,
    total_distributed BIGINT DEFAULT 0,
    balance BIGINT DEFAULT 0,
    updated_at DATETIME DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    INDEX idx_factory (factory_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- 采购记录（SaaS->工厂）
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
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- 额度消耗流水
CREATE TABLE IF NOT EXISTS lc_quota_consumption (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    store_id BIGINT NOT NULL,
    factory_id BIGINT,
    quota_type VARCHAR(20) NOT NULL COMMENT 'TRYON/MODEL',
    agent_type VARCHAR(50) COMMENT 'MAVIS/PRODUCT/CONTENT/VIDEO/FRONTEND/MARKETING/DATA/AFTERSALE',
    tryon_count INT DEFAULT 1 COMMENT '火山消耗次数',
    model_tokens BIGINT DEFAULT 0 COMMENT '模型消耗token数',
    remark VARCHAR(500),
    source VARCHAR(50) COMMENT 'STORE_TRYON/ONLINE_TRYON/AGENT',
    ref_id BIGINT COMMENT '关联业务ID',
    created_at DATETIME DEFAULT CURRENT_TIMESTAMP,
    INDEX idx_store (store_id),
    INDEX idx_factory (factory_id),
    INDEX idx_time (created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;