-- 查看手机号 13851918986 的所有用户记录
SELECT id, username, nickname, phone, site_id, openid, created_at 
FROM lc_user 
WHERE phone = '13851918986'
ORDER BY id;
