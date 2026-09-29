-- LC-TEST-001 后台数据同步验证
SELECT id, order_no, user_id, total_amount, status, processing_status, created_at FROM lc_order WHERE order_no LIKE 'API1790645280%';
SELECT id, order_no, member_id, total_amount, status, processing_status, delivery_mode, consumer_phone, created_at FROM lc_spectacle_order WHERE order_no LIKE 'API1790645280%';
SHOW TABLES LIKE 'lc_store_refund';
SELECT id, refund_type, status, reason, refund_amount, order_id, customer_phone, created_at FROM lc_store_refund WHERE customer_phone='13900001111';
SELECT COLUMN_NAME FROM information_schema.COLUMNS WHERE TABLE_SCHEMA='lenscabin_com' AND TABLE_NAME='lc_spectacle_order' AND COLUMN_NAME IN ('processing_status','processing_progress','processing_node','processor_name','express_company','express_no');
