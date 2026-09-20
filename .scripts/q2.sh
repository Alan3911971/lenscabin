#!/bin/bash
echo '=== lc_store_member columns ==='
mysql -ulenscabin_com -p3jDKD2z5Y8j6yEcS lenscabin_com 2>/dev/null <<'EOF'
DESCRIBE lc_store_member;
EOF
echo '=== lc_customer_profile columns ==='
mysql -ulenscabin_com -p3jDKD2z5Y8j6yEcS lenscabin_com 2>/dev/null <<'EOF'
DESCRIBE lc_customer_profile;
EOF
