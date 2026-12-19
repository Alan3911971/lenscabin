-- ============================================================
-- LensCabin 数据库迁移脚本 (PROC-10 采购出库物流 + 付款流水)
-- 执行: mysql -h localhost -u lenscabin_com -p lenscabin_com < db/migration_proc10_purchase_payment.sql
-- 内容:
--   1) lc_purchase_order 增加物流字段 logistics_company / tracking_no
--   2) 新建付款流水表 lc_purchase_payment
-- ============================================================

-- ===== 1. 采购单物流字段 =====
ALTER TABLE lc_purchase_order ADD COLUMN IF NOT EXISTS logistics_company VARCHAR(50) COMMENT '物流公司: SF(顺丰)/YT(圆通)/ZT(中通)/DB(德邦)/PICKUP(门店自提)';
ALTER TABLE lc_purchase_order ADD COLUMN IF NOT EXISTS tracking_no VARCHAR(100) COMMENT '快递单号';

-- ===== 2. 采购付款流水表 =====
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
