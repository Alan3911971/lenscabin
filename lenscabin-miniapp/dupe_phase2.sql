-- LC-DU-001 阶段2：清理重复手机号（保留最早id）+ 建唯一索引
-- 备份已完成：lc_user_bak_20260929（20行全量）

-- 0) 先看将被删除的重复用户明细
SELECT u.id, u.phone, u.username, u.nickname, u.created_at
FROM lc_user u
WHERE u.phone IS NOT NULL AND u.phone <> ''
  AND u.id NOT IN (SELECT MIN(id) FROM lc_user WHERE phone IS NOT NULL AND phone <> '' GROUP BY phone)
ORDER BY u.phone, u.id;

-- 1) 删除重复（保留每组最早 id）
DELETE FROM lc_user
WHERE phone IS NOT NULL AND phone <> ''
  AND id NOT IN (SELECT MIN(id) FROM lc_user WHERE phone IS NOT NULL AND phone <> '' GROUP BY phone);

SELECT 'after_cleanup' AS step, COUNT(*) AS total_rows FROM lc_user;

-- 2) 建唯一索引
ALTER TABLE lc_user ADD UNIQUE INDEX idx_phone (phone);

-- 3) 验证：索引 + 剩余重复
SHOW INDEX FROM lc_user WHERE Key_name = 'idx_phone';
SELECT phone, COUNT(*) AS cnt FROM lc_user WHERE phone IS NOT NULL AND phone <> '' GROUP BY phone HAVING COUNT(*) > 1;
SELECT 'final_dup_groups' AS step, COUNT(*) AS dup_groups FROM (SELECT phone FROM lc_user WHERE phone IS NOT NULL AND phone <> '' GROUP BY phone HAVING COUNT(*) > 1) t;
