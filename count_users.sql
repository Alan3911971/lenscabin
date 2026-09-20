-- 查看所有用户
SELECT COUNT(*) AS total_users FROM lc_user;

-- 查看 site_id=1 的用户
SELECT COUNT(*) AS users_site1 FROM lc_user WHERE site_id = 1;
