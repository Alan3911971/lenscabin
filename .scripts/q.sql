SELECT id, username, real_name, role, store_id FROM lc_store_staff WHERE username IS NOT NULL AND username != '' LIMIT 10;
SELECT id, username, role FROM lc_user LIMIT 5;
