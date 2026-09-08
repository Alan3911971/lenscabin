-- PH1-12 门店库存管理: 统一库存 + 入库/出库日志
-- 与 StoreInventory / StockInLog / StockOutLog 实体对应

CREATE TABLE IF NOT EXISTS lc_store_inventory (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    store_id BIGINT NOT NULL,
    sku_type VARCHAR(10) NOT NULL,           -- FRAME / LENS
    sku_id BIGINT NOT NULL,                  -- frameId 或 lensId
    sku_name VARCHAR(200),
    quantity INT DEFAULT 0,
    location VARCHAR(50),                    -- 库位
    created_at DATETIME DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    UNIQUE KEY uk_store_sku (store_id, sku_type, sku_id)
);

CREATE TABLE IF NOT EXISTS lc_stock_in_log (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    store_id BIGINT NOT NULL,
    sku_type VARCHAR(10) NOT NULL,
    sku_id BIGINT NOT NULL,
    sku_name VARCHAR(200),
    qty INT NOT NULL,
    supplier VARCHAR(100),                   -- 供应商
    batch_no VARCHAR(50),                    -- 批号
    location VARCHAR(50),                    -- 库位
    operator VARCHAR(50),
    created_at DATETIME DEFAULT CURRENT_TIMESTAMP,
    KEY idx_store_time (store_id, created_at)
);

CREATE TABLE IF NOT EXISTS lc_stock_out_log (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    store_id BIGINT NOT NULL,
    sku_type VARCHAR(10) NOT NULL,
    sku_id BIGINT NOT NULL,
    sku_name VARCHAR(200),
    qty INT NOT NULL,
    order_id BIGINT,                         -- 关联配镜单 lc_spectacle_order.id
    reason VARCHAR(200),                     -- 出库原因
    operator VARCHAR(50),
    created_at DATETIME DEFAULT CURRENT_TIMESTAMP,
    KEY idx_store_time (store_id, created_at)
);
