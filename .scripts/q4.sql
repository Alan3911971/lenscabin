SELECT id, username, ip, fail_count, last_try_time, locked_until FROM lc_login_fail ORDER BY id DESC LIMIT 10;
