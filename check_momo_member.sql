-- 查看会员表里的用户
SELECT id, store_id, name, phone, wechat_openid, user_id, created_at 
FROM lc_store_member 
WHERE phone = '13851918986'
ORDER BY id;
