-- 查看昵称是默默的用户
SELECT id, username, nickname, phone, site_id, openid, created_at 
FROM lc_user 
WHERE nickname = '默默'
ORDER BY id;
