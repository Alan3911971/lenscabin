SELECT id, username, phone FROM lc_user WHERE username LIKE 'lcdu001%';
SELECT 'test_users' AS step, COUNT(*) AS c FROM lc_user WHERE username LIKE 'lcdu001%';
