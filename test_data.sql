-- LensCabin 测试数据 v3 (修正所有字段)
-- 执行: mysql -u lenscabin_com -p'密码' lenscabin_com < test_data.sql

-- 分类
INSERT IGNORE INTO lc_category (id, name, sort_order, site_id) VALUES
(1, '太阳镜', 1, 1),
(2, '近视镜', 2, 1),
(3, '老花镜', 3, 1),
(4, '隐形眼镜', 4, 1),
(5, '运动镜', 5, 1);

-- 测试门店 (字段: store_name)
INSERT IGNORE INTO lc_store (id, store_name, address, phone, factory_id, status) VALUES
(2, '试镜仓体验店(河西)', '南京市建邺区河西大街100号', '025-88889999', 1, 'ACTIVE'),
(3, '试镜仓体验店(新街口)', '南京市秦淮区中山南路50号', '025-88887777', 1, 'ACTIVE');

-- 测试用户 (密码: admin123)
INSERT IGNORE INTO lc_site_user (id, username, password, role, phone, site_id, status) VALUES
(4, 'store_admin', '$2a$10$N.zmdr9k7uOCQb376NoUnuTJ8iAt6Z5EHsM8lE9lBOsl7iKTVKIUi', 'STORE_ADMIN', '13800001111', 1, 'ACTIVE'),
(5, 'guide01', '$2a$10$N.zmdr9k7uOCQb376NoUnuTJ8iAt6Z5EHsM8lE9lBOsl7iKTVKIUi', 'STORE_STAFF', '13800002222', 1, 'ACTIVE'),
(6, 'customer01', '$2a$10$N.zmdr9k7uOCQb376NoUnuTJ8iAt6Z5EHsM8lE9lBOsl7iKTVKIUi', 'CUSTOMER', '13800003333', 1, 'ACTIVE');

-- 门店员工 (字段: real_name, username, password)
INSERT IGNORE INTO lc_store_staff (id, store_id, username, password, real_name, role, phone, status) VALUES
(2, 1, 'store_admin', '$2a$10$N.zmdr9k7uOCQb376NoUnuTJ8iAt6Z5EHsM8lE9lBOsl7iKTVKIUi', '门店管理员', 'STORE_ADMIN', '13800001111', 'ACTIVE'),
(3, 1, 'guide01', '$2a$10$N.zmdr9k7uOCQb376NoUnuTJ8iAt6Z5EHsM8lE9lBOsl7iKTVKIUi', '导购小王', 'GUIDE', '13800002222', 'ACTIVE');

-- 商家额度定价
INSERT IGNORE INTO lc_store_quota_pricing (id, factory_id, quota_type, unit_price, description, updated_at) VALUES
(1, 1, 'TRYON', 0.0500, 'AI试戴单价(元/次)', NOW()),
(2, 1, 'MODEL', 0.0001, '3D建模单价(元/token)', NOW());

-- 门店额度余额
INSERT IGNORE INTO lc_store_quota_tryon (id, store_id, total_recharged, total_consumed, balance) VALUES
(2, 2, 0, 0, 0),
(3, 3, 0, 0, 0);

INSERT IGNORE INTO lc_store_quota_model (id, store_id, total_recharged, total_consumed, balance) VALUES
(1, 1, 0, 0, 0),
(2, 2, 0, 0, 0),
(3, 3, 0, 0, 0);
