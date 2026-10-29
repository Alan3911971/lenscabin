#!/bin/bash
# =============================================================================
# 补回 10-28 勒索删库静默丢掉的两张表数据
#
#   目标表：lc_quota_topup        （预期 5 行，含真实微信支付 LC1793107657119500A8521）
#           lc_prescription_package（预期 1 行，id=1 测试套餐A）
#   数据源：/tmp/bk.sql（10-28 09:43 failover 快照，8.3MB，含 202 张 CREATE TABLE）
#
# 【默认 dry-run，不动生产】—— 必须显式 `--apply` 才写生产库。
#   理由：这是灾后补数，源是快照而不是在线库，行数/内容都可能与预期不符；
#         先导入临时库核对行数与关键字段，确认无误再写生产，是唯一能回滚的顺序。
#
# 用法（在服务器本地执行，或解封后由任一会话上传执行）：
#   bash recover_missing_rows_1029.sh          # dry-run，只核对
#   bash recover_missing_rows_1029.sh --apply  # 核对通过后再写生产
#
# 凭据：依赖 /root/.my.cnf（600，10-28 加固后外置，应用同源），脚本内不出现任何密码。
# =============================================================================
set -uo pipefail

SRC=/tmp/bk.sql
DRYDB=lenscabin_dryrun_1029
PRODDB=lenscabin_com
T1=lc_quota_topup
T2=lc_prescription_package
EXPECT_T1=5
EXPECT_T2=1
APPLY=0
[ "${1:-}" = "--apply" ] && APPLY=1

MY="mysql"                       # 走 /root/.my.cnf
die() { echo "!! $*"; exit 1; }

echo "===== [0] 前置检查 ====="
[ -f "$SRC" ] || die "源 $SRC 不存在"
[ -r /root/.my.cnf ] || die "/root/.my.cnf 不可读（脚本不内置密码）"
$MY -e "SELECT 1" >/dev/null 2>&1 || die "MySQL 连不上（凭据或 socket 问题）"
echo "源大小=$(stat -c%s "$SRC") 字节；MySQL 连通 OK"

echo
echo "===== [1] 抽取 DDL + INSERT 到临时文件 ====="
WORK=$(mktemp -d)
trap 'rm -rf "$WORK"' EXIT

# DDL：整段 CREATE TABLE ... ENGINE=...;
python3 - "$SRC" "$WORK" <<'PY'
import re, sys, io
src, out = sys.argv[1], sys.argv[2]
s = io.open(src, encoding="utf-8", errors="replace").read()
for t in ["lc_quota_topup", "lc_prescription_package"]:
    m = re.search(r"CREATE TABLE `" + t + r"`.*?ENGINE=[^;]*;", s, re.S)
    if not m:
        print("!! 未找到 %s 的 DDL" % t); sys.exit(1)
    io.open(out + "/" + t + ".ddl.sql", "w", encoding="utf-8").write(m.group(0) + "\n")
    print("    DDL %-26s %d 字节" % (t, len(m.group(0))))
PY
[ $? -eq 0 ] || die "DDL 抽取失败"

# INSERT：整行（grep 出来的一行就是一条扩展 INSERT）
grep "^INSERT INTO \`$T1\`\|^INSERT INTO \`$T2\`" "$SRC" > "$WORK/rows.sql"
n1=$(grep -c "^INSERT INTO \`$T1\`" "$WORK/rows.sql")
n2=$(grep -c "^INSERT INTO \`$T2\`" "$WORK/rows.sql")
echo "    INSERT 语句条数：$T1=$n1  $T2=$n2"
[ "$n1" -eq 1 ] || die "$T1 的 INSERT 条数不是 1（=$n1），源结构变了，停手人工核对"
[ "$n2" -eq 1 ] || die "$T2 的 INSERT 条数不是 1（=$n2），源结构变了，停手人工核对"

echo
echo "===== [2] dry-run：导入临时库 $DRYDB 并核对行数 ====="
$MY -e "DROP DATABASE IF EXISTS $DRYDB; CREATE DATABASE $DRYDB CHARACTER SET utf8mb4;" 2>&1
$MY "$DRYDB" < "$WORK/$T1.ddl.sql" 2>&1
$MY "$DRYDB" < "$WORK/$T2.ddl.sql" 2>&1
$MY "$DRYDB" < "$WORK/rows.sql" 2>&1

c1=$($MY -N -B -e "SELECT COUNT(*) FROM $DRYDB.$T1")
c2=$($MY -N -B -e "SELECT COUNT(*) FROM $DRYDB.$T2")
echo "    dry-run 行数：$T1=$c1（预期 $EXPECT_T1）  $T2=$c2（预期 $EXPECT_T2）"

echo
echo "===== [3] 内容抽样（人工确认用） ====="
$MY --table -e "SELECT id, store_id, quota_type, amount, source, create_time FROM $DRYDB.$T1 ORDER BY id" 2>&1
$MY --table -e "SELECT id, store_id, name, price, status FROM $DRYDB.$T2 ORDER BY id" 2>&1

echo
echo "===== [4] 生产库当前状态（写入前） ====="
p1=$($MY -N -B -e "SELECT COUNT(*) FROM $PRODDB.$T1")
p2=$($MY -N -B -e "SELECT COUNT(*) FROM $PRODDB.$T2")
echo "    生产当前：$T1=$p1 行   $T2=$p2 行"

if [ "$c1" -ne "$EXPECT_T1" ] || [ "$c2" -ne "$EXPECT_T2" ]; then
    die "dry-run 行数与预期不符，禁止写生产（预期 $EXPECT_T1/$EXPECT_T2，实为 $c1/$c2）"
fi
echo "    ✅ dry-run 行数符合预期"

if [ "$APPLY" -ne 1 ]; then
    echo
    echo "===== dry-run 结束，未写生产 ====="
    echo "确认上面抽样无误后，执行： bash $0 --apply"
    exit 0
fi

echo
echo "===== [5] 写生产（--apply） ====="
TS=$(date +%Y%m%d-%H%M%S)
BK=/opt/lenscabin/backup-db/prod_before_recover_rows_$TS.sql
mkdir -p /opt/lenscabin/backup-db
mysqldump "$PRODDB" $T1 $T2 > "$BK" 2>/dev/null
echo "    写入前备份：$BK ($(stat -c%s "$BK") 字节)"
[ "$(stat -c%s "$BK")" -gt 200 ] || die "备份太小，判定失败，停手"

$MY "$PRODDB" < "$WORK/rows.sql" 2>&1

echo
echo "===== [6] 写入后复核 ====="
a1=$($MY -N -B -e "SELECT COUNT(*) FROM $PRODDB.$T1")
a2=$($MY -N -B -e "SELECT COUNT(*) FROM $PRODDB.$T2")
echo "    写入后：$T1=$a1（预期 $EXPECT_T1）  $T2=$a2（预期 $EXPECT_T2）"
$MY --table -e "SELECT id, store_id, quota_type, amount, source FROM $PRODDB.$T1 ORDER BY id" 2>&1
$MY --table -e "SELECT id, store_id, name, price, status FROM $PRODDB.$T2 ORDER BY id" 2>&1

if [ "$a1" -eq "$EXPECT_T1" ] && [ "$a2" -eq "$EXPECT_T2" ]; then
    echo "✅ 补数完成，行数符合预期。回滚点：$BK"
else
    echo "!! 行数不符，请用备份回滚：$BK"
    exit 1
fi
