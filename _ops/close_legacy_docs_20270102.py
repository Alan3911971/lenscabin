"""2027-01-02 用户授权「全部做完」：历史测试/草稿单作废与零差异盘点关单。

口径（均不改账面库存数量）：
- 入库单 #1/#2/#4（测试供应商 / 文本解析草稿，从未入账）→ CANCELLED
- 盘点单 #1/#2（diff=0，实盘=账面）→ COMPLETED
- 订单 #150/#151（12-30 AI 拆单验收残留 PENDING，库存流水净归零）→ CANCELLED（双表同步）
"""
import subprocess
import sys
from pathlib import Path

SQL = Path(__file__).resolve().parent / "sql" / "change-20270102-03-legacy-docs-close.sql"

SSH = [
    "ssh", "-o", "BatchMode=yes", "-o", "ConnectTimeout=20",
    "-o", "HostKeyAlgorithms=+ssh-rsa", "-o", "PubkeyAcceptedAlgorithms=+ssh-rsa",
    "-o", "KexAlgorithms=+diffie-hellman-group1-sha1", "tycloud",
]

REMOTE = r"""set -euo pipefail
CFG=/root/.my.cnf
DB=lenscabin_com
BAK=/root/lc_legacy_docs.bak-20270102.sql
if [ ! -f "$BAK" ]; then
  mysqldump --defaults-file=$CFG --no-tablespaces --single-transaction \
    $DB lc_inbound_order lc_stocktake lc_spectacle_order lc_order > "$BAK"
fi
echo "BACKUP=$(wc -c < "$BAK") bytes"

BEFORE=$(mysql --defaults-file=$CFG -N -e "select sum(quantity) from $DB.lc_store_inventory_log;")
echo "INV_LOG_SUM_BEFORE=$BEFORE"

mysql --defaults-file=$CFG $DB < /root/lc_change_20270102_03.sql

AFTER=$(mysql --defaults-file=$CFG -N -e "select sum(quantity) from $DB.lc_store_inventory_log;")
echo "INV_LOG_SUM_AFTER=$AFTER"
[ "$BEFORE" = "$AFTER" ] || { echo "FATAL: 库存流水发生变化"; exit 1; }

echo "=== FINAL STATE ==="
mysql --defaults-file=$CFG -e "
select id,order_no,status from $DB.lc_inbound_order order by id;
select id,stocktake_no,status,completed_at from $DB.lc_stocktake order by id;
select id,order_no,status from $DB.lc_spectacle_order where id in (150,151) order by id;
select id,order_no,status from $DB.lc_order where order_no in ('GO202612302229462162','GO202612302229465966') order by id;
select 'PENDING_INBOUND', count(*) from $DB.lc_inbound_order where status='PENDING';
select 'UNFINISHED_STOCKTAKE', count(*) from $DB.lc_stocktake where status<>'COMPLETED';
select 'PENDING_150_151', count(*) from $DB.lc_spectacle_order where id in (150,151) and status='PENDING';
"
"""

up = subprocess.run(SSH + ["cat > /root/lc_change_20270102_03.sql"],
                    input=SQL.read_bytes().replace(b"\r\n", b"\n"), capture_output=True)
if up.returncode != 0:
    sys.stderr.write("SQL UPLOAD FAILED: " + up.stderr.decode("utf-8", errors="replace"))
    sys.exit(up.returncode)

p = subprocess.run(SSH + ["bash -s --"], input=REMOTE.replace("\r\n", "\n").encode("utf-8"),
                   capture_output=True)
sys.stdout.write(p.stdout.decode("utf-8", errors="replace"))
if p.stderr:
    sys.stderr.write("STDERR: " + p.stderr.decode("utf-8", errors="replace")[-1500:])
sys.exit(p.returncode)
