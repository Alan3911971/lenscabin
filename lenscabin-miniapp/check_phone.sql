SELECT id, username, phone FROM lc_user WHERE phone = '13851918986';
SELECT 'count_with_phone' AS step, COUNT(*) AS c FROM lc_user WHERE phone IS NOT NULL AND phone <> '';
