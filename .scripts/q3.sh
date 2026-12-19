#!/bin/bash
echo '=== store_member channel distribution ==='
mysql -ulenscabin_com -p${DB_PASSWORD:CHANGE_ME_SEE_SERVER} lenscabin_com 2>/dev/null <<'EOF'
SELECT channel, COUNT(*) AS cnt FROM lc_store_member GROUP BY channel ORDER BY cnt DESC;
EOF
echo '=== customer_profile mini_openid stats ==='
mysql -ulenscabin_com -p${DB_PASSWORD:CHANGE_ME_SEE_SERVER} lenscabin_com 2>/dev/null <<'EOF'
SELECT COUNT(*) AS total,
       SUM(CASE WHEN mini_openid IS NOT NULL AND mini_openid<>'' THEN 1 ELSE 0 END) AS has_mini_openid,
       SUM(CASE WHEN openid IS NOT NULL AND openid<>'' THEN 1 ELSE 0 END) AS has_openid,
       SUM(CASE WHEN union_id IS NOT NULL AND union_id<>'' THEN 1 ELSE 0 END) AS has_unionid,
       SUM(CASE WHEN phone IS NOT NULL AND phone<>'' THEN 1 ELSE 0 END) AS has_phone
FROM lc_customer_profile;
EOF
echo '=== recent 10 customer_profile ==='
mysql -ulenscabin_com -p${DB_PASSWORD:CHANGE_ME_SEE_SERVER} lenscabin_com 2>/dev/null <<'EOF'
SELECT id, phone, nickname, LEFT(mini_openid,15) AS mini, LEFT(openid,15) AS openid, LEFT(union_id,15) AS unionid, created_at
FROM lc_customer_profile ORDER BY id DESC LIMIT 10;
EOF
