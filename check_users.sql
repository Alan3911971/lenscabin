-- 查看重复用户的详细信息
SELECT id, username, nickname, phone, site_id, openid, created_at 
FROM lc_user 
WHERE id IN (32, 35, 36, 38)
ORDER BY id;
