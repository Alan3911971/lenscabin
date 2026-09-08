-- PH1-21 通知中心 + 数据报表: 通知表 + 通知模板表 + 种子模板
-- 与 StoreNotify / NotificationTemplate 实体对应
-- 注意: 新通知表 lc_notification 取代早期简化版 lc_store_notification(保留兼容不动)

CREATE TABLE IF NOT EXISTS lc_notification (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    store_id BIGINT NOT NULL COMMENT '门店级通知;0=平台级',
    user_id BIGINT DEFAULT NULL COMMENT '指定接收店员;NULL=门店全员可见',
    type VARCHAR(20) NOT NULL COMMENT 'SYSTEM/ORDER/FOLLOW/PICKUP/REPAIR/MARKETING/SETTLEMENT',
    title VARCHAR(100) NOT NULL,
    content VARCHAR(1000) NOT NULL,
    ref_type VARCHAR(20) DEFAULT NULL COMMENT '关联单据类型: spectacle_order/repair_order/return_order',
    ref_id BIGINT DEFAULT NULL COMMENT '关联单据ID(点击跳转)',
    channel VARCHAR(20) DEFAULT 'INBOX' COMMENT 'INBOX站内/SMS短信/WECHAT微信(后两者一期占位)',
    send_status VARCHAR(20) DEFAULT 'SENT' COMMENT 'SENT已发(站内即达)/PENDING_CHANNEL渠道未接入/FAILED',
    read_flag TINYINT DEFAULT 0 COMMENT '0未读/1已读',
    read_at DATETIME DEFAULT NULL,
    created_at DATETIME DEFAULT CURRENT_TIMESTAMP,
    KEY idx_store_read (store_id, read_flag, created_at),
    KEY idx_user (user_id, read_flag),
    KEY idx_type (store_id, type)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='门店通知中心';

CREATE TABLE IF NOT EXISTS lc_notification_template (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    type VARCHAR(20) NOT NULL,
    code VARCHAR(50) NOT NULL UNIQUE COMMENT '模板编码 PICKUP_ARRIVED/REPAIR_DONE/SETTLEMENT_DONE...',
    title_tpl VARCHAR(100) NOT NULL COMMENT '支持 {var} 占位',
    content_tpl VARCHAR(1000) NOT NULL,
    channel VARCHAR(20) DEFAULT 'INBOX',
    enabled TINYINT DEFAULT 1,
    created_at DATETIME DEFAULT CURRENT_TIMESTAMP
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='通知模板';

-- 种子模板 5 条 (幂等: code 唯一, 重复执行不覆盖已改文案)
INSERT IGNORE INTO lc_notification_template (type, code, title_tpl, content_tpl, channel, enabled) VALUES
('PICKUP',    'PICKUP_ARRIVED', '配镜到货通知',     '配镜单 {orderNo} 已到店，请通知顾客凭取镜码 {pickupCode} 到店取镜。', 'INBOX', 1),
('REPAIR',    'REPAIR_DONE',    '维修完成通知',     '维修单 {customerName}（{repairType}）已维修完成，请通知顾客到店取件。', 'INBOX', 1),
('ORDER',     'RETURN_RESULT',  '退换审核结果',     '退换货单 {refundNo} 审核结果：{result}。{reason}', 'INBOX', 1),
('SETTLEMENT','SETTLEMENT_DONE','日结完成通知',     '{staffName} 已完成 {date} 日结，现金-收银差异 {difference} 元，请店长核对。', 'INBOX', 1),
('SYSTEM',    'STOCK_LOW',      '低库存预警',       'SKU {skuName} 库存仅剩 {quantity} 件，请及时补货。', 'INBOX', 1);

-- 权限模块 key 接入 (notify/report) — 为全部门店种默认行 (幂等 INSERT IGNORE)
-- notify 全员默认开; report 仅 MANAGER 开(业绩数据敏感,参照 PH1-20 种入模式)
INSERT IGNORE INTO lc_store_role_permission (store_id, role, module_key, allowed, created_at, updated_at)
SELECT s.id, 'MANAGER', 'notify', 1, NOW(), NOW() FROM lc_store s;
INSERT IGNORE INTO lc_store_role_permission (store_id, role, module_key, allowed, created_at, updated_at)
SELECT s.id, 'STAFF', 'notify', 1, NOW(), NOW() FROM lc_store s;
INSERT IGNORE INTO lc_store_role_permission (store_id, role, module_key, allowed, created_at, updated_at)
SELECT s.id, 'OPTICIAN', 'notify', 1, NOW(), NOW() FROM lc_store s;
INSERT IGNORE INTO lc_store_role_permission (store_id, role, module_key, allowed, created_at, updated_at)
SELECT s.id, 'MANAGER', 'report', 1, NOW(), NOW() FROM lc_store s;
INSERT IGNORE INTO lc_store_role_permission (store_id, role, module_key, allowed, created_at, updated_at)
SELECT s.id, 'STAFF', 'report', 0, NOW(), NOW() FROM lc_store s;
INSERT IGNORE INTO lc_store_role_permission (store_id, role, module_key, allowed, created_at, updated_at)
SELECT s.id, 'OPTICIAN', 'report', 0, NOW(), NOW() FROM lc_store s;
