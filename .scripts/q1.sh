#!/bin/bash
mysql -ulenscabin_com -p${DB_PASSWORD:CHANGE_ME_SEE_SERVER} lenscabin_com 2>/dev/null <<'EOF'
SHOW TABLES LIKE '%member%';
EOF
echo '---'
mysql -ulenscabin_com -p${DB_PASSWORD:CHANGE_ME_SEE_SERVER} lenscabin_com 2>/dev/null <<'EOF'
SHOW TABLES LIKE '%customer%';
EOF
