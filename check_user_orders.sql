SELECT id, nickname, phone, openid 
FROM lc_user 
WHERE phone = '13851918986';

SELECT COUNT(*) as order_count 
FROM lc_spectacle_order 
WHERE consumer_phone = '13851918986';
