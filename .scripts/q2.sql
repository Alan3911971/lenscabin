SELECT id, username, real_name, role, LEFT(password, 20) AS pwd_prefix FROM lc_store_staff WHERE username IN ('sjdz','store_admin','guide01') LIMIT 5;
SELECT id, username, role, LEFT(password, 20) AS pwd_prefix FROM lc_user WHERE username IN ('admin_1','admin') LIMIT 5;
