-- 查找重复手机号的用户记录
SELECT phone, COUNT(*) AS cnt, GROUP_CONCAT(id ORDER BY id) AS ids 
FROM lc_user 
WHERE phone IS NOT NULL AND phone != '' 
GROUP BY phone 
HAVING cnt > 1;

-- 查找重复昵称的用户记录
SELECT nickname, COUNT(*) AS cnt, GROUP_CONCAT(id ORDER BY id) AS ids 
FROM lc_user 
WHERE nickname IS NOT NULL AND nickname != '' 
GROUP BY nickname 
HAVING cnt > 1;
