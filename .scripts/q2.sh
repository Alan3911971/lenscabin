#!/bin/bash
echo '=== lc_store_member columns ==='
mysql -ulenscabin_com -p${DB_PASSWORD:CHANGE_ME_SEE_SERVER} lenscabin_com 2>/dev/null <<'EOF'
DESCRIBE lc_store_member;
EOF
echo '=== lc_customer_profile columns ==='
mysql -ulenscabin_com -p${DB_PASSWORD:CHANGE_ME_SEE_SERVER} lenscabin_com 2>/dev/null <<'EOF'
DESCRIBE lc_customer_profile;
EOF
