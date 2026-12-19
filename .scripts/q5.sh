#!/bin/bash
echo '=== lc_store_member all (store 1) ==='
mysql -ulenscabin_com -p${DB_PASSWORD:CHANGE_ME_SEE_SERVER} lenscabin_com 2>/dev/null <<'EOF'
SELECT id, store_id, name, phone, channel, user_id, wechat_openid, created_at FROM lc_store_member ORDER BY id;
EOF
echo '=== lc_user CUSTOMER with openid ==='
mysql -ulenscabin_com -p${DB_PASSWORD:CHANGE_ME_SEE_SERVER} lenscabin_com 2>/dev/null <<'EOF'
SELECT id, phone, LEFT(openid,20) AS openid, created_at FROM lc_user WHERE role='CUSTOMER' AND openid IS NOT NULL AND openid<>'' ORDER BY id;
EOF
