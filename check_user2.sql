-- 查看用户信息
SELECT id, nickname, phone, site_id, openid 
FROM lc_user 
WHERE phone = '18924071446';

-- 查看试戴记录
SELECT id, customer_id, frame_name, created_at 
FROM lc_tryon_record 
WHERE customer_id IN (35, 36);

-- 查看订单
SELECT id, order_no, member_id, consumer_name, consumer_phone, created_at 
FROM lc_spectacle_order 
WHERE member_id IN (35, 36)
ORDER BY id DESC LIMIT 10;
