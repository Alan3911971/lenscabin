#!/usr/bin/env bash
# =============================================================================
# 生产发版前置自检（强制门禁）
#
# 依据：OPS-SOP-2026-001 V1.0《天翼云宝塔服务器 开发接入与发版规范》
#   §5.2 Java 发版 8 步 · §6.2 数据库变更 5 步 · §10.1 发布窗口 · §10.2 禁止时段
#   规矩 222（接入与发版必须遵循规范）、规矩 248（本脚本缺一不可）
#
# 为什么会有这个脚本：
#   2026-10-31 08:05 我在周六上午直接 ALTER TABLE + 重启 merchant，
#   既没读规范、也没做变更前备份、也不在发布窗口内（坑 #142）。
#   人（包括 AI）在"事情看起来很简单"的时候最容易跳步骤，
#   所以把步骤变成脚本：过不了就 exit 1，不靠自觉。
#
# 用法：
#   bash scripts/pre-deploy-verify.sh                      # 默认 java+db 都要过
#   CHANGE_TYPE=java bash scripts/pre-deploy-verify.sh     # 只发 jar
#   CHANGE_TYPE=db   bash scripts/pre-deploy-verify.sh     # 只改库
#   APPROVED=1 bash scripts/pre-deploy-verify.sh           # 窗口外但已获人工批准
#
# 退出码：0 = 全部通过；1 = 有 FAIL，禁止发版
# =============================================================================
set -uo pipefail

SERVICE="${SERVICE:-lenscabin-merchant}"
JAR_LOCAL="${JAR_LOCAL:-mod-merchant/target/mod-merchant-1.0.0-SNAPSHOT.jar}"
JAR_REMOTE="${JAR_REMOTE:-/opt/lenscabin/mod-merchant.jar}"
DB_NAME="${DB_NAME:-lenscabin_com}"
CHANGE_TYPE="${CHANGE_TYPE:-both}"     # java | db | both
APPROVED="${APPROVED:-0}"              # 1 = 已获窗口外审批（必须在发版记录里写明审批人）
SSH_HOST="${SSH_HOST:-tycloud}"
# 规范 §2.3 / 附录 D 指定的团队部署密钥，不是 ~/.ssh/id_ed25519！
SSH_KEY="${SSH_KEY:-$HOME/.ssh/tycloud-deploy.key}"
SSH_KEY_FP_EXPECT="SHA256:jdqfsrQOH4tZyPNxdKpquN7Qun1Vx0sRf8fl2pZyl3c"

SSH_OPTS=(-o StrictHostKeyChecking=no -o ConnectTimeout=15
  -o HostKeyAlgorithms=+ssh-rsa -o PubkeyAcceptedAlgorithms=+ssh-rsa
  -o KexAlgorithms=+diffie-hellman-group1-sha1 -i "$SSH_KEY")

FAIL=0
WARN=0
ok() { printf '  [PASS] %s\n' "$*"; }
ng() { printf '  [FAIL] %s\n' "$*"; FAIL=$((FAIL + 1)); }
wn() { printf '  [WARN] %s\n' "$*"; WARN=$((WARN + 1)); }
sec() { printf '\n== %s ==\n' "$*"; }

rsh() { ssh "${SSH_OPTS[@]}" "$SSH_HOST" "$@"; }

echo "==================================================================="
echo " 发版前置自检  service=$SERVICE  type=$CHANGE_TYPE  $(date '+%Y-%m-%d %H:%M:%S %a')"
echo "==================================================================="

# ── 1. 接入合规（§2.3 / 附录 D）────────────────────────────────────────────
sec "1. 接入合规（团队部署密钥）"
if [ ! -f "$SSH_KEY" ]; then
  ng "私钥不存在：$SSH_KEY。规范附录 D 要求用 ~/.ssh/tycloud-deploy.key，不是 id_ed25519"
else
  KEY_FP=$(ssh-keygen -lf "$SSH_KEY" 2>/dev/null | awk '{print $2}')
  if [ "$KEY_FP" = "$SSH_KEY_FP_EXPECT" ]; then
    ok "私钥指纹符合附录 D：$KEY_FP"
  else
    ng "私钥指纹不符！规范要求 $SSH_KEY_FP_EXPECT，当前=$KEY_FP
         用了 \"ssh -i 某把钥\" 就会绕过 ~/.ssh/config 里的正确配置。直接用 ssh tycloud，别显式传 -i"
  fi
fi
# 权限检查必须分平台：Windows 的 NTFS 下 chmod 不生效（stat 恒为 644），
# 等效手段是 icacls 收紧 ACL。只判 chmod 会在 Windows 上永远 FAIL，等于噪声。
case "$(uname -s)" in
  MSYS*|MINGW*|CYGWIN*)
    WINPATH=$(cygpath -w "$SSH_KEY" 2>/dev/null || echo "$SSH_KEY")
    ACL=$(icacls "$WINPATH" 2>/dev/null | tr -d '\r')
    ENT=$(printf '%s' "$ACL" | grep -o ':(\(I\)\?\(\w\+\)' | wc -l | tr -d ' ')
    if printf '%s' "$ACL" | grep -q '(I)'; then
      ng "私钥 ACL 仍含继承权限（(I)），规范 §2.2 要求仅本人可读。执行：
         icacls \"$WINPATH\" /inheritance:r /grant:r \"\$env:USERNAME:F\""
    elif [ "${ENT:-0}" -gt 1 ]; then
      ng "私钥 ACL 有 $ENT 个授权主体，规范 §2.2 要求仅本人。执行 icacls /inheritance:r 收紧"
    else
      ok "私钥 ACL 仅当前用户（Windows 等效 600）：$(printf '%s' "$ACL" | head -1 | awk '{print $NF}')"
    fi
    ;;
  *)
    KEYMODE=$(stat -c %a "$SSH_KEY" 2>/dev/null)
    if [ -n "$KEYMODE" ] && [ "$KEYMODE" != "600" ] && [ "$KEYMODE" != "400" ]; then
      ng "私钥权限=$KEYMODE，规范 §2.2 要求 600（chmod 600 $SSH_KEY）"
    else
      ok "私钥权限=$KEYMODE"
    fi
    ;;
esac

# ── 2. 发布窗口（§10.1 / §10.2）────────────────────────────────────────────
sec "2. 发布窗口合规"
DOW=$(date +%u)      # 1=Mon .. 7=Sun
HM=$((10#$(date +%H)))

# 禁止时段优先判断
if [ "$DOW" -le 5 ] && [ "$HM" -ge 9 ] && [ "$HM" -lt 11 ]; then
  ng "处于禁止发布时段：工作日 09:00-11:00（业务高峰，§10.2）"
fi
if [ "$DOW" -le 5 ] && [ "$HM" -ge 14 ] && [ "$HM" -lt 17 ]; then
  ng "处于禁止发布时段：工作日 14:00-17:00（业务高峰，§10.2）"
fi

IN_WINDOW=0
NOTE=""
case "$CHANGE_TYPE" in
  java)
    if [ "$DOW" -le 5 ] && [ "$HM" -ge 20 ] && [ "$HM" -le 22 ]; then
      IN_WINDOW=1; NOTE="工作日小版本窗口 20:00-23:00"
    fi ;;
  db)
    if [ "$DOW" -le 5 ] && [ "$HM" -eq 22 ]; then
      IN_WINDOW=1; NOTE="工作日数据库变更窗口 22:00-23:00"
    fi ;;
  both)
    if [ "$DOW" -le 5 ] && [ "$HM" -eq 22 ]; then
      IN_WINDOW=1; NOTE="含库变更 ⇒ 按数据库窗口 22:00-23:00"
    fi ;;
  *) ng "CHANGE_TYPE 只能是 java / db / both，当前=$CHANGE_TYPE" ;;
esac

if [ "$IN_WINDOW" = 1 ]; then
  ok "在发布窗口内：$NOTE"
elif [ "$APPROVED" = 1 ]; then
  wn "窗口外执行，但 APPROVED=1（须在发版记录写明审批人与批准时间，§10.3）"
else
  ng "不在发布窗口（当前 $(date '+%m-%d %H:%M %a')，CHANGE_TYPE=$CHANGE_TYPE）。§10.1 规定：小版本=工作日20:00-23:00 / 库变更=工作日22:00-23:00；已获批准请 APPROVED=1 重跑"
fi

# ── 3. 本地构建产物（§5.2 步骤 1）──────────────────────────────────────────
# §1.2 一次只做一件事：库变更与代码发版不许混在同一次
if [ "$CHANGE_TYPE" = "both" ]; then
  wn "CHANGE_TYPE=both：§1.2 要求「一次只做一件事」，库变更与发版应拆两次并间隔观察
         2026-10-31 就是把 DDL 和换 jar 混在一次里做的（坑 #142 第 8 条违规）"
fi

sec "3. 本地构建产物"
if [ "$CHANGE_TYPE" = "db" ]; then
  ok "CHANGE_TYPE=db，跳过 jar 检查"
elif [ ! -f "$JAR_LOCAL" ]; then
  ng "本地 jar 不存在：$JAR_LOCAL（先 mvn -Pprod -DskipTests package）"
else
  L_SHA=$(sha256sum "$JAR_LOCAL" | awk '{print $1}')
  L_SIZE=$(wc -c <"$JAR_LOCAL")
  if [ "$L_SIZE" -lt 10000000 ]; then
    ng "本地 jar 只有 ${L_SIZE} 字节，明显不是 fat jar（构建不完整）"
  else
    ok "本地 jar sha256=$L_SHA size=${L_SIZE}B"
  fi
fi

# ── 4. 生产现状与备份（§5.2 步骤 3）────────────────────────────────────────
sec "4. 生产现状"
if ! rsh "test -f $JAR_REMOTE"; then
  ng "生产 jar 不存在：$JAR_REMOTE（路径写错了？）"
else
  R_SHA=$(rsh "sha256sum $JAR_REMOTE | awk '{print \$1}'" 2>/dev/null | tr -d '\r')
  R_TS=$(rsh "stat -c %y $JAR_REMOTE" 2>/dev/null | tr -d '\r')
  ok "生产 jar sha256=$R_SHA mtime=$R_TS"
  if [ "$CHANGE_TYPE" != "db" ] && [ "${L_SHA:-}" = "$R_SHA" ]; then
    wn "本地与生产 jar 完全相同 —— 确认你真的要发（还是忘了重新构建？）"
  fi
fi

BK=$(rsh "ls -1t /opt/lenscabin/backup/mod-merchant.jar.* 2>/dev/null | head -1" 2>/dev/null | tr -d '\r')
if [ -n "$BK" ]; then
  ok "可用的 jar 回滚点：$BK"
else
  ng "找不到任何 jar 备份（/opt/lenscabin/backup/mod-merchant.jar.*），回滚无路"
fi

# ── 5. 数据库强制备份（§6.2 步骤 1）────────────────────────────────────────
sec "5. 数据库备份（改库强制）"
if [ "$CHANGE_TYPE" = "java" ]; then
  ok "CHANGE_TYPE=java，跳过（但发版后若新增 JPA 字段，ddl-auto=update 会自动改库）"
else
  TODAY=$(date +%Y%m%d)
  DBK=$(rsh "ls -1t /opt/lenscabin/backup/db/db-${DB_NAME}-${TODAY}_*.gz 2>/dev/null | head -1" 2>/dev/null | tr -d '\r')
  if [ -z "$DBK" ]; then
    ng "今天没有 ${DB_NAME} 的备份。先执行（注意 --no-tablespaces，否则业务账号会因缺 PROCESS 权限报错）：
         mysqldump --defaults-file=/root/.my.cnf --single-transaction --routines --triggers --no-tablespaces ${DB_NAME} > /opt/lenscabin/backup/db/db-${DB_NAME}-${TODAY}_HHMMSS.sql && gzip \$_"
  else
    DBK_SIZE=$(rsh "wc -c < $DBK" 2>/dev/null | tr -d '\r')
    if [ "${DBK_SIZE:-0}" -lt 10240 ]; then
      ng "备份文件只有 ${DBK_SIZE} 字节（${DBK}），基本是空库或导出失败，不得继续（§6.2）"
    else
      ok "备份存在：$DBK（${DBK_SIZE}B）"
    fi
  fi
fi

# ── 6. 变更脚本入库与命名（§6.3）──────────────────────────────────────────
sec "6. 变更脚本"
if [ "$CHANGE_TYPE" = "java" ]; then
  ok "CHANGE_TYPE=java，跳过"
else
  TODAY=$(date +%Y%m%d)
  CS=$(ls -1 _ops/sql/change-"$TODAY"-*.sql 2>/dev/null | head -1)
  if [ -z "$CS" ]; then
    ng "没有今天的入库变更脚本（_ops/sql/change-${TODAY}-*.sql）。§6.3：变更必须写成脚本入库，禁止临时拼 SQL"
  else
    ok "变更脚本：$CS"
    if grep -qiE "^-- *ALTER TABLE|^ALTER TABLE" "$CS"; then
      wn "脚本含 ALTER TABLE —— MySQL 5.7 无 ADD COLUMN IF NOT EXISTS，重复执行会报 duplicate，执行前先查 information_schema"
    fi
  fi
fi

# ── 7. Agent 相关结构就绪（本次发版特有的依赖检查）──────────────────────
sec "7. Agent 依赖表结构"
if [ "$CHANGE_TYPE" = "db" ]; then
  ok "CHANGE_TYPE=db，跳过"
else
  T=$(rsh "mysql --defaults-file=/root/.my.cnf -N -B -e \"select count(*) from information_schema.tables where table_schema='${DB_NAME}' and table_name='lc_agent_state';\"" 2>/dev/null | tr -d '\r')
  C=$(rsh "mysql --defaults-file=/root/.my.cnf -N -B -e \"select count(*) from information_schema.columns where table_schema='${DB_NAME}' and table_name='lc_agent_task' and column_name='parent_id';\"" 2>/dev/null | tr -d '\r')
  [ "${T:-0}" = "1" ] && ok "lc_agent_state 存在" || wn "lc_agent_state 不存在（应用启动时会自建，但建议预置）"
  [ "${C:-0}" = "1" ] && ok "lc_agent_task.parent_id 存在" || wn "parent_id 不存在（ddl-auto=update 会自动加）"
fi

# ── 8. 服务健康基线 ───────────────────────────────────────────────────────
sec "8. 服务健康基线"
ACT=$(rsh "systemctl is-active $SERVICE" 2>/dev/null | tr -d '\r')
[ "$ACT" = "active" ] && ok "$SERVICE 当前 active" || ng "$SERVICE 当前不是 active（$ACT），先查清再发版"
NR=$(rsh "systemctl show -p NRestarts --value $SERVICE" 2>/dev/null | tr -d '\r')
ok "NRestarts=$NR（发版前基线，发版后应仍为 0）"

# ── 汇总 ──────────────────────────────────────────────────────────────────
echo ""
echo "==================================================================="
if [ "$FAIL" -gt 0 ]; then
  echo " 结论：FAIL × $FAIL，WARN × $WARN ⇒ 禁止发版"
  echo "==================================================================="
  exit 1
fi
echo " 结论：全部通过（WARN × $WARN）⇒ 可以发版"
echo " 下一步：bash /opt/lenscabin/deploy_merchant.sh  然后按 §5.2 步骤 6-8 验收"
echo "==================================================================="
exit 0
