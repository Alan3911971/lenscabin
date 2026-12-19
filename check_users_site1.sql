-- 查看 site_id=1 的用户
SELECT id, nickname, phone, site_id, created_at 
FROM lc_user 
WHERE site_id = 1
ORDER BY id DESC;
