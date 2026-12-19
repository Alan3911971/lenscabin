-- 查看用户信息
SELECT id, username, nickname, phone, site_id, openid, created_at 
FROM lc_user 
WHERE phone = '18924071446';

-- 查看会员表信息
SELECT id, store_id, name, phone, wechat_openid, user_id, created_at 
FROM lc_store_member 
WHERE phone = '18924071446';
