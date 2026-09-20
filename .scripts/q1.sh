#!/bin/bash
mysql -ulenscabin_com -p3jDKD2z5Y8j6yEcS lenscabin_com 2>/dev/null <<'EOF'
SHOW TABLES LIKE '%member%';
EOF
echo '---'
mysql -ulenscabin_com -p3jDKD2z5Y8j6yEcS lenscabin_com 2>/dev/null <<'EOF'
SHOW TABLES LIKE '%customer%';
EOF
