-- 查看用户信息
SELECT id, nickname, phone, site_id, openid, avatar, created_at 
FROM lc_user 
WHERE phone = '18924071446';

-- 查看会员信息
SELECT id, store_id, name, phone, wechat_openid, user_id, channel, created_at 
FROM lc_store_member 
WHERE phone = '18924071446';
