-- 查看用户信息
SELECT id, nickname, phone, site_id, openid 
FROM lc_user 
WHERE phone = '13851918986';

-- 查看试戴记录
SELECT id, customer_id, frame_name, created_at 
FROM lc_tryon_record 
WHERE customer_id IN (SELECT id FROM lc_user WHERE phone = '13851918986')
ORDER BY id DESC LIMIT 10;

-- 查看订单
SELECT id, order_no, member_id, consumer_name, consumer_phone, created_at 
FROM lc_spectacle_order 
WHERE member_id IN (SELECT id FROM lc_user WHERE phone = '13851918986')
ORDER BY id DESC LIMIT 10;
