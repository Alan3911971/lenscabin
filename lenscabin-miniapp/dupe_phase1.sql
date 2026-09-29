-- LC-DU-001 阶段1：备份 lc_user 表 + 查询重复手机号（只读，不删数据）
CREATE TABLE IF NOT EXISTS lc_user_bak_20260929 AS SELECT * FROM lc_user;
SELECT 'backup_created' AS step, COUNT(*) AS rows FROM lc_user_bak_20260929;

SELECT phone, COUNT(*) AS cnt, MIN(id) AS keep_id, GROUP_CONCAT(id) AS dup_ids
FROM lc_user
WHERE phone IS NOT NULL AND phone <> ''
GROUP BY phone
HAVING COUNT(*) > 1
ORDER BY cnt DESC;

SELECT 'dup_groups' AS step, COUNT(*) AS groups FROM (
  SELECT phone FROM lc_user WHERE phone IS NOT NULL AND phone <> ''
  GROUP BY phone HAVING COUNT(*) > 1
) t;
