#!/bin/bash
echo '=== lc_user role distribution ==='
mysql -ulenscabin_com -p${DB_PASSWORD:CHANGE_ME_SEE_SERVER} lenscabin_com 2>/dev/null <<'EOF'
SELECT role, status, COUNT(*) AS cnt FROM lc_user GROUP BY role, status;
EOF
echo '=== lc_user with openid (mini/wechat users) ==='
mysql -ulenscabin_com -p${DB_PASSWORD:CHANGE_ME_SEE_SERVER} lenscabin_com 2>/dev/null <<'EOF'
SELECT COUNT(*) AS total,
       SUM(CASE WHEN openid IS NOT NULL AND openid<>'' THEN 1 ELSE 0 END) AS has_openid,
       SUM(CASE WHEN union_id IS NOT NULL AND union_id<>'' THEN 1 ELSE 0 END) AS has_unionid,
       SUM(CASE WHEN phone IS NOT NULL AND phone<>'' THEN 1 ELSE 0 END) AS has_phone
FROM lc_user WHERE role='CUSTOMER';
EOF
echo '=== recent 10 customer users ==='
mysql -ulenscabin_com -p${DB_PASSWORD:CHANGE_ME_SEE_SERVER} lenscabin_com 2>/dev/null <<'EOF'
SELECT id, phone, LEFT(nickname,15) AS nick, LEFT(openid,15) AS openid, LEFT(union_id,15) AS unionid, created_at
FROM lc_user WHERE role='CUSTOMER' ORDER BY id DESC LIMIT 10;
EOF
echo '=== store wechat config ==='
mysql -ulenscabin_com -p${DB_PASSWORD:CHANGE_ME_SEE_SERVER} lenscabin_com 2>/dev/null <<'EOF'
SELECT store_id, LEFT(mini_app_id,20) AS mini_appid, (mini_app_secret IS NOT NULL AND mini_app_secret<>'') AS has_mini_secret, LEFT(mp_app_id,20) AS mp_appid
FROM lc_store_wechat_config;
EOF
