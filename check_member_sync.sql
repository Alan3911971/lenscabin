-- 查看所有用户
SELECT id, nickname, phone, site_id, openid, created_at 
FROM lc_user 
ORDER BY id DESC;

-- 查看所有会员
SELECT id, store_id, name, phone, wechat_openid, user_id, channel, created_at 
FROM lc_store_member 
ORDER BY id DESC;
