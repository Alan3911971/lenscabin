SELECT COUNT(*) AS total_users FROM lc_user;
SELECT COUNT(*) AS dup_groups FROM (
  SELECT phone FROM lc_user WHERE phone IS NOT NULL AND phone <> '' GROUP BY phone HAVING COUNT(*) > 1
) t;
SHOW INDEX FROM lc_user WHERE Key_name = 'idx_phone';
SELECT COUNT(*) AS bak_rows FROM lc_user_bak_20260929;
