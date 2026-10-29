#!/bin/bash
# =============================================================================
# 补回 10-28 勒索删库静默丢掉的两张表数据
#
#   目标表：lc_quota_topup        （预期 5 行，含真实微信支付 LC1793107657119500A8521）
#           lc_prescription_package（预期 1 行，id=1 测试套餐A）
#   数据源：/tmp/bk.sql（10-28 09:43 failover 快照，8.3MB，含 202 张 CREATE TABLE）
#
# 用法（在服务器本地执行）：
#   bash recover_missing_rows_1029.sh           # dry-run，只核对后 ROLLBACK
#   bash recover_missing_rows_1029.sh --apply   # 核对通过后写生产
#
# 凭据：依赖 /root/.my.cnf（600，10-28 加固后外置），脚本内不出现任何密码。
#
# ---------------------------------------------------------------------------
# 【为什么必须用「带列名 INSERT」而不是直接灌 bk.sql 的原句】
#
#   bk.sql 里 lc_quota_topup 的列序是：
#     id,store_id,factory_id,quota_type,amount,channel,unit_price,total_amount,
#     payment_ref,status,balance_after,operator,remark,created_at
#   而生产当前物理列序（2026-10-29 实查 information_schema）是字母序：
#     id,amount,balance_after,channel,created_at,factory_id,operator,payment_ref,
#     quota_type,remark,status,store_id,total_amount,unit_price
#
#   列名集合相同、顺序完全不同。无列名 `INSERT ... VALUES` 按**物理列序**落值，
#   会把 store_id 灌进 amount、把 remark 灌进 status……而且因为大量数字列可以
#   隐式转换，MySQL **不报错**，直接静默写坏。
#   → 所以本脚本先把原句解析出来、按 DDL 里的列名重写成带列名形式，再导入。
#     带列名后按名字映射，物理列序怎么变都安全。
#
# 【为什么 dry-run 用「事务 + ROLLBACK」而不是建临时库】
#   应用账号 lenscabin_com 没有 CREATE DATABASE 权限（2026-10-29 实测
#   ERROR 1044），而取 root 密码属于凭据红线，不值得为一个 dry-run 去碰。
#   事务回滚的验证强度其实更高：跑的是**生产真实表**，列序、字符集、唯一键、
#   非空约束全都一致；ROLLBACK 后 COUNT 归零即证明未留痕。
#
# 【回滚方案（写坏了怎么办）】
#   两张表在补数前均为 COUNT(*)=0，所以精确回滚就是：
#     DELETE FROM lc_quota_topup WHERE id BETWEEN 1 AND 5;
#     DELETE FROM lc_prescription_package WHERE id=1;
#   --apply 模式另外会 mysqldump 一份写入前快照到 /opt/lenscabin/backup-db/。
# =============================================================================
set -uo pipefail

SRC=/tmp/bk.sql
PRODDB=lenscabin_com
T1=lc_quota_topup
T2=lc_prescription_package
EXPECT_T1=5
EXPECT_T2=1
EXPECT_SUM_AMOUNT=2007596          # 5 行 amount 合计（1000000+1000000+700+6796+100）
APPLY=0
[ "${1:-}" = "--apply" ] && APPLY=1

MY="mysql"                          # 走 /root/.my.cnf
die() { echo "!! $*"; exit 1; }

echo "===== [0] 前置检查 ====="
[ -f "$SRC" ] || die "源 $SRC 不存在"
[ -r /root/.my.cnf ] || die "/root/.my.cnf 不可读（脚本不内置密码）"
$MY -e "SELECT 1" >/dev/null 2>&1 || die "MySQL 连不上（凭据或 socket 问题）"
echo "源大小=$(stat -c%s "$SRC") 字节；MySQL 连通 OK"

echo
echo "===== [1] 解析 bk.sql，重写成带列名 INSERT ====="
WORK=$(mktemp -d)
trap 'rm -rf "$WORK"' EXIT
SQLF="$WORK/recover_cols.sql"

python3 - "$SRC" "$SQLF" <<'PY' || die "解析失败，停手"
import io, re, sys

src_path, out_path = sys.argv[1], sys.argv[2]
src = io.open(src_path, encoding="utf-8", errors="replace").read()
TABLES = ["lc_quota_topup", "lc_prescription_package"]


def ddl_columns(t):
    m = re.search(r"CREATE TABLE `" + t + r"` \((.*?)\n\) ENGINE", src, re.S)
    if not m:
        raise SystemExit("!! %s DDL 未找到" % t)
    cols = []
    for line in m.group(1).split("\n"):
        cm = re.match(r"^\s*`([A-Za-z0-9_]+)`\s+", line)
        if cm:
            cols.append(cm.group(1))
    return cols


def values_body(t):
    """从 INSERT 起始处扫描括号取完整 VALUES。
    不用正则按 ';' 截断：bk.sql 的字符串值里含分号，会提前截断（实测踩到）。"""
    head = "INSERT INTO `%s` VALUES " % t
    i = src.find(head)
    if i < 0:
        raise SystemExit("!! %s 的 INSERT 未找到" % t)
    j = i + len(head)
    k, depth, inq, esc = j, 0, False, False
    end = None
    while k < len(src):
        ch = src[k]
        if esc:
            esc = False
        elif ch == "\\":
            esc = True
        elif inq:
            if ch == "'":
                inq = False
        elif ch == "'":
            inq = True
        elif ch == "(":
            depth += 1
        elif ch == ")":
            depth -= 1
        elif ch == ";" and depth == 0:
            end = k
            break
        k += 1
    if end is None:
        raise SystemExit("!! %s 的 VALUES 未正常闭合" % t)
    return src[j:end]


def split_tuples(s):
    """拆出每个 (...) 元组。元组**内部**的逗号必须保留，只有 depth==0 的逗号才是元组分隔。"""
    depth, tuples, cur, inq, esc = 0, [], "", False, False
    for ch in s:
        if esc:
            cur += ch
            esc = False
            continue
        if ch == "\\":
            cur += ch
            esc = True
            continue
        if inq:
            cur += ch
            if ch == "'":
                inq = False
            continue
        if ch == "'":
            inq = True
            cur += ch
            continue
        if ch == "(":
            depth += 1
            if depth > 1:
                cur += ch
        elif ch == ")":
            depth -= 1
            if depth == 0:
                tuples.append(cur)
                cur = ""
            else:
                cur += ch
        elif ch == "," and depth == 0:
            continue
        elif depth >= 1:
            cur += ch
    return tuples


def count_fields(tup):
    depth, n, inq, esc = 0, 1, False, False
    for ch in tup:
        if esc:
            esc = False
            continue
        if ch == "\\":
            esc = True
            continue
        if inq:
            if ch == "'":
                inq = False
            continue
        if ch == "'":
            inq = True
            continue
        if ch == "(":
            depth += 1
        elif ch == ")":
            depth -= 1
        elif ch == "," and depth == 0:
            n += 1
    return n


out_lines, ok = [], True
for t in TABLES:
    cols = ddl_columns(t)
    tuples = split_tuples(values_body(t))
    counts = [count_fields(x) for x in tuples]
    bad = [i for i, c in enumerate(counts) if c != len(cols)]
    print("    %-26s 列数=%2d 元组数=%d 字段数=%s 不符=%d"
          % (t, len(cols), len(tuples), sorted(set(counts)), len(bad)))
    if bad:
        print("    !! 字段数与列数不符的元组下标=%s" % bad[:5])
        ok = False
        continue
    collist = ",".join("`%s`" % c for c in cols)
    out_lines.append("INSERT INTO `%s` (%s) VALUES (%s);"
                     % (t, collist, "),(".join(tuples)))

if not ok:
    raise SystemExit(1)
io.open(out_path, "w", encoding="utf-8").write("\n".join(out_lines) + "\n")
print("    生成 %s（%d 字节）" % (out_path, len("\n".join(out_lines))))
PY
[ -s "$SQLF" ] || die "生成文件为空"

echo
echo "===== [2] 写入前备份（dry-run 也需要：非空表要走 DELETE 式验证） ====="
TS=$(date +%Y%m%d-%H%M%S)
BK=/opt/lenscabin/backup-db/prod_before_recover_rows_$TS.sql
mkdir -p /opt/lenscabin/backup-db
mysqldump "$PRODDB" "$T1" "$T2" > "$BK" 2>/dev/null
[ -s "$BK" ] || die "备份失败，停手"
echo "    $BK ($(stat -c%s "$BK") 字节)"

p1=$($MY -N -B -e "SELECT COUNT(*) FROM $PRODDB.$T1")
p2=$($MY -N -B -e "SELECT COUNT(*) FROM $PRODDB.$T2")
echo "    生产当前：$T1=$p1 行   $T2=$p2 行"

echo
echo "===== [3] dry-run：事务内导入 → 校验 → ROLLBACK ====="
DRY="$WORK/dry.sql"
{
    echo "START TRANSACTION;"
    # 表非空时（补数已完成/重复执行），先在事务内清空再导入，
    # 这样 dry-run 任何时候都可复跑；ROLLBACK 后原数据原样恢复。
    if [ "$p1" -ne 0 ] || [ "$p2" -ne 0 ]; then
        echo "DELETE FROM $T1;"
        echo "DELETE FROM $T2;"
    fi
    cat "$SQLF"
    echo "SELECT 'DRY_T1', COUNT(*) FROM $T1;"
    echo "SELECT 'DRY_T2', COUNT(*) FROM $T2;"
    echo "SELECT 'DRY_SUM', SUM(amount) FROM $T1;"
    echo "SELECT id,store_id,quota_type,amount,channel,IFNULL(unit_price,'-'),IFNULL(total_amount,'-'),IFNULL(payment_ref,'-'),status FROM $T1 ORDER BY id;"
    echo "SELECT id,store_id,package_name,price,status,product_ids FROM $T2;"
    echo "ROLLBACK;"
    echo "SELECT 'POST_T1', COUNT(*) FROM $T1;"
    echo "SELECT 'POST_T2', COUNT(*) FROM $T2;"
} > "$DRY"

DRYOUT=$($MY "$PRODDB" < "$DRY" 2>&1) || { echo "$DRYOUT"; die "dry-run 执行失败"; }
echo "$DRYOUT" | sed 's/^/    /'

# 注意：即使加了 -N，/root/.my.cnf 里的 column-names 仍会让 mysql 打出表头行，
# 所以这里必须额外用「第二列是纯数字」过滤掉表头，否则会取到 "COUNT(*)"。
pick() { echo "$DRYOUT" | awk -v k="$1" '$1==k && $2 ~ /^[0-9]+$/ {print $2; exit}'; }
dc1=$(pick DRY_T1)
dc2=$(pick DRY_T2)
dsum=$(pick DRY_SUM)
pc1=$(pick POST_T1)
pc2=$(pick POST_T2)

echo
echo "===== [4] dry-run 判定 ====="
[ "$dc1" = "$EXPECT_T1" ]  || die "dry-run $T1=$dc1，预期 $EXPECT_T1"
[ "$dc2" = "$EXPECT_T2" ]  || die "dry-run $T2=$dc2，预期 $EXPECT_T2"
[ "$dsum" = "$EXPECT_SUM_AMOUNT" ] || die "dry-run amount 合计=$dsum，预期 $EXPECT_SUM_AMOUNT（列错位的典型症状）"
[ "$pc1" = "$p1" ] && [ "$pc2" = "$p2" ] || die "ROLLBACK 后计数未还原（当前 $T1=$pc1/$T2=$pc2，应为 $p1/$p2），事务可能已提交，立即人工介入"
echo "    行数 $dc1/$dc2、amount 合计 $dsum、回滚后计数还原为 $p1/$p2 —— 全部通过"

if [ "$APPLY" -ne 1 ]; then
    echo
    echo "===== dry-run 结束，未写生产 ====="
    echo "确认上面抽样无误后执行：bash $0 --apply"
    exit 0
fi

echo
echo "===== [5] 写生产前：确认目标表干净 ====="
if [ "$p1" -ne 0 ] || [ "$p2" -ne 0 ]; then
    die "$T1/$T2 已有数据（$p1/$p2 行），重复导入会撞主键。请先人工核对，确认是重复执行后再手动处理"
fi
echo "    干净，可以写入"

echo
echo "===== [6] 写入生产 ====="
$MY "$PRODDB" < "$SQLF" || die "写入失败，用备份回滚：$BK"
echo "    写入完成"

echo
echo "===== [7] 写入后复核 ====="
a1=$($MY -N -B -e "SELECT COUNT(*) FROM $PRODDB.$T1")
a2=$($MY -N -B -e "SELECT COUNT(*) FROM $PRODDB.$T2")
asum=$($MY -N -B -e "SELECT SUM(amount) FROM $PRODDB.$T1")
echo "    $T1=$a1（预期 $EXPECT_T1）  $T2=$a2（预期 $EXPECT_T2）  amount 合计=$asum（预期 $EXPECT_SUM_AMOUNT）"
$MY --table -e "SELECT id,store_id,quota_type,amount,channel,unit_price,total_amount,payment_ref,status,balance_after FROM $PRODDB.$T1 ORDER BY id"
$MY --table -e "SELECT id,store_id,package_name,price,status,product_ids FROM $PRODDB.$T2"

if [ "$a1" -eq "$EXPECT_T1" ] && [ "$a2" -eq "$EXPECT_T2" ] && [ "$asum" = "$EXPECT_SUM_AMOUNT" ]; then
    echo "✅ 补数完成。回滚点：$BK"
    echo "   精确回滚：DELETE FROM $T1 WHERE id BETWEEN 1 AND 5; DELETE FROM $T2 WHERE id=1;"
else
    echo "!! 复核不符，用备份回滚：$BK"
    exit 1
fi
