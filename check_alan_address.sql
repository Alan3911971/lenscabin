-- 查看用户信息
SELECT id, nickname, phone, site_id, openid, created_at 
FROM lc_user 
WHERE phone = '13851918986';

-- 查看地址信息
SELECT id, user_id, consignee, phone, address, region, is_default, created_at 
FROM lc_address 
WHERE user_id = 32;
