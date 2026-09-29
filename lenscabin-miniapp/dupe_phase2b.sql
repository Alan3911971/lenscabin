-- LC-DU-001 阶段2b：清理重复手机号（保留最早id）+ 建唯一索引
-- 备份已完成：lc_user_bak_20260929

-- 1) 删除重复（保留每组最早 id）—— 双层派生表规避 MySQL 1093
DELETE FROM lc_user
WHERE id IN (
  SELECT dup_id FROM (
    SELECT u.id AS dup_id FROM lc_user u
    JOIN (SELECT phone, MIN(id) AS mid FROM lc_user WHERE phone IS NOT NULL AND phone <> '' GROUP BY phone HAVING COUNT(*) > 1) k
      ON u.phone = k.phone AND u.id <> k.mid
  ) t
);

SELECT 'after_cleanup' AS step, COUNT(*) AS total_rows FROM lc_user;

-- 2) 建唯一索引
ALTER TABLE lc_user ADD UNIQUE INDEX idx_phone (phone);

-- 3) 验证：索引 + 剩余重复
SHOW INDEX FROM lc_user WHERE Key_name = 'idx_phone';
SELECT phone, COUNT(*) AS cnt FROM lc_user WHERE phone IS NOT NULL AND phone <> '' GROUP BY phone HAVING COUNT(*) > 1;
SELECT 'final_dup_groups' AS step, COUNT(*) AS dup_groups FROM (SELECT phone FROM lc_user WHERE phone IS NOT NULL AND phone <> '' GROUP BY phone HAVING COUNT(*) > 1) t;
