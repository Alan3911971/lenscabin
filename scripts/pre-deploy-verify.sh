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
# ── SSH 目标解析 ────────────────────────────────────────────────────────────
# 旧版把别名写死成 tycloud、密钥写死成 tycloud-deploy-20261102，换机或换钥后
# 第 1 节直接 FAIL，且 -i 指向不存在的文件会让后续 rsh 全失败 → 4/7/8 节静默跳过，
# 门禁「看着绿」其实三项远端检查一项没跑（LC-DEPLOY-SSHEXPIRE-1109）。
# 现在：别名从 ~/.ssh/config 里按 HostName 反查，密钥交给 config 决定。
PROD_IP="${PROD_IP:-121.229.160.2}"
if [ -z "${SSH_HOST:-}" ]; then
  SSH_HOST=$(awk -v ip="$PROD_IP" '
    /^[Hh]ost[ \t]+/ && $2 !~ /[*?]/ { h = $2 }
    /^[ \t]*HostName[ \t]+/ { if ($2 == ip && h != "") { print h; exit } }
  ' "$HOME/.ssh/config" 2>/dev/null | tr -d '\r')
  [ -z "$SSH_HOST" ] && SSH_HOST=tycloud
fi
# 规矩 240：只用别名，禁显式 -i（-i 会覆盖 config，曾因此用个人钥登生产，坑 #143）。
# SSH_KEY 留空 = 完全信任 config；只有排障时才 SSH_KEY=... 临时覆盖。
SSH_KEY="${SSH_KEY:-}"

# 指纹白名单：EXPECT = 团队密钥（合规，可空格分隔多把，应对轮换）；DENY = 个人钥、不得用于生产。
# 均可被环境变量覆盖：服务器换钥时用 SSH_KEY_FP_EXPECT=... 追加，而不是把脚本改死。
# 坑 #178 的镜像问题：2026-11-02 换钥后默认值只留一把，换机/回滚即误 FAIL；
# 2026-11-10 用户补发 附录 D 指定钥（jdqfsrQOH4t，服务端 authorized_keys 仍在），改为白名单。
SSH_KEY_FP_EXPECT="${SSH_KEY_FP_EXPECT:-SHA256:jdqfsrQOH4tZyPNxdKpquN7Qun1Vx0sRf8fl2pZyl3c SHA256:6TL36sGmt8sWXPZwfuTv9Yf6iYYQ4nPZhQIYqhZrS0Q SHA256:q3GwocXgRbFGcm2bKLOxPTbiKCl2e+KF8jddfJbpyKU}"
SSH_KEY_FP_DENY="${SSH_KEY_FP_DENY:-SHA256:LJ0h9ZGq6Bcges6cJopu0g6lfeRhXMEWgzUs7z8u1/E}"

SSH_OPTS=(-o StrictHostKeyChecking=no -o ConnectTimeout=15
  -o HostKeyAlgorithms=+ssh-rsa -o PubkeyAcceptedAlgorithms=+ssh-rsa
  -o KexAlgorithms=+diffie-hellman-group1-sha1)
[ -n "$SSH_KEY" ] && SSH_OPTS+=(-i "$SSH_KEY")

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
sec "1. 接入合规（生效密钥指纹）"
TARGET_DESC=$(ssh -G "$SSH_HOST" 2>/dev/null | awk '
  /^hostname /{h=$2} /^port /{p=$2} /^user /{u=$2} /^identityfile /{k=$2}
  END{printf "%s@%s:%s", u, h, p}')
echo "  目标：$SSH_HOST → ${TARGET_DESC:-解析失败}  （显式别名，不传 -i）"

# 生效钥 = config 实际会用的那一把。旧版只看 $SSH_KEY，一旦两者不是同一把，
# 门禁校验的和真正登录生产的根本不是同一个文件（坑 #143 的同类风险）。
EFF_KEY=$(ssh -G "$SSH_HOST" 2>/dev/null | awk '/^identityfile /{print $2; exit}' | tr -d '\r')
[ -z "$EFF_KEY" ] && EFF_KEY="$SSH_KEY"

if [ -z "$EFF_KEY" ] || [ ! -f "$EFF_KEY" ]; then
  ng "解析不到生效私钥（ssh -G $SSH_HOST 无 identityfile）：[${EFF_KEY:-空}]
         修 ~/.ssh/config 该 Host 的 IdentityFile，或 SSH_KEY=/path/to/key 覆盖后重跑"
else
  KEY_FP=$(ssh-keygen -lf "$EFF_KEY" 2>/dev/null | awk '{print $2}')
  # DENY 先判：个人钥即使误列入白名单也必须 FAIL，不能靠顺序侥幸放行。
  if [ "$KEY_FP" = "$SSH_KEY_FP_DENY" ]; then
    ng "生效钥是被规范标注为『个人钥』的 $KEY_FP（$(basename "$EFF_KEY")）。
         能连上 ≠ 合规。处置：换成团队部署钥并改 ~/.ssh/config 的 IdentityFile，
         再由运维从生产 /root/.ssh/authorized_keys 移除这把个人钥公钥。
         临时绕过（仅排障，须记入发版记录）：SSH_KEY_FP_DENY=$KEY_FP 后重跑"
  elif case " $SSH_KEY_FP_EXPECT " in *" $KEY_FP "*) true ;; *) false ;; esac; then
    ok "生效钥指纹合规（团队部署钥）：$KEY_FP"
  else
    wn "生效钥指纹未登记：$KEY_FP（$(basename "$EFF_KEY")）
         若这是团队新钥，把它写进规范附录 D 并设 SSH_KEY_FP_EXPECT=$KEY_FP"
  fi
fi
# 权限检查必须分平台：Windows 的 NTFS 下 chmod 不生效（stat 恒为 644），
# 等效手段是 icacls 收紧 ACL。只判 chmod 会在 Windows 上永远 FAIL，等于噪声。
case "$(uname -s)" in
  MSYS*|MINGW*|CYGWIN*)
    WINPATH=$(cygpath -w "$EFF_KEY" 2>/dev/null || echo "$EFF_KEY")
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
    KEYMODE=$(stat -c %a "$EFF_KEY" 2>/dev/null)
    if [ -n "$KEYMODE" ] && [ "$KEYMODE" != "600" ] && [ "$KEYMODE" != "400" ]; then
      ng "私钥权限=$KEYMODE，规范 §2.2 要求 600（chmod 600 $EFF_KEY）"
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
# ALLOW_PEAK=1：仅在「用户明确书面授权破例」时使用（例如 2026-12-14 周一上午
#   用户选择「现在就发（破例）」）。默认 0 —— §10.2 业务高峰硬红线不可被
#   APPROVED=1 覆盖（APPROVED 只管"窗口外"，不管"禁止时段"）。
#   用 ALLOW_PEAK 是为了：破例留痕、可审计，而不是改判断条件。
if [ "${ALLOW_PEAK:-0}" = "1" ]; then
  wn "ALLOW_PEAK=1：已获书面授权，跳过 §10.2 业务高峰禁止时段检查（须在发版记录写明审批人与理由）"
elif [ "$DOW" -le 5 ] && [ "$HM" -ge 9 ] && [ "$HM" -lt 11 ]; then
  ng "处于禁止发布时段：工作日 09:00-11:00（业务高峰，§10.2；如已获书面授权可加 ALLOW_PEAK=1）"
elif [ "$DOW" -le 5 ] && [ "$HM" -ge 14 ] && [ "$HM" -lt 17 ]; then
  ng "处于禁止发布时段：工作日 14:00-17:00（业务高峰，§10.2；如已获书面授权可加 ALLOW_PEAK=1）"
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

# ── 3b. 构建产物未回流源目录（2026-11-09 构建产物自查通报 §四）──────────────
# 机理：产物被写回 src/ 后，下一次构建会把它当输入，「越构建越脏」形成正反馈；
# 更隐蔽的是 src 里那份同名类/资源会在 classpath 上排到真编译产物前面，
# 改了不生效还以为改了（文档 §三③）。判据不靠人肉看，两条硬断言 + 一条告警：
#   ① src/ 下 0 个二进制；② jar 内自有类必须都能在源码找到；③ 跨模块同路径资源。
sec "3b. 构建产物未回流源目录"

SRC_ARTIFACTS=$(find . \( -name .git -o -name node_modules -o -name target -o -name build \) -prune -o \
  -type d -name src -print 2>/dev/null | while read -r d; do
    find "$d" -type f \( -name '*.class' -o -name '*.jar' -o -name '*.war' \
                       -o -name '*.kotlin_module' \) 2>/dev/null
  done)
if [ -n "$SRC_ARTIFACTS" ]; then
  ng "src/ 下发现构建产物 $(printf '%s\n' "$SRC_ARTIFACTS" | wc -l | tr -d ' ') 个（产物回流源目录）：
$(printf '%s\n' "$SRC_ARTIFACTS" | head -5 | sed 's/^/         /')
         处理：删掉它们并在 .gitignore 里加对应规则；然后确认 pom 没有把 target 回拷进 src 的配置"
else
  ok "src/ 下无 .class/.jar/.war/.kotlin_module"
fi

if [ -f "$JAR_LOCAL" ] && command -v unzip >/dev/null 2>&1; then
  JAR_FQCN=$(
    unzip -Z1 "$JAR_LOCAL" 2>/dev/null \
      | grep '^BOOT-INF/classes/.*\.class$' \
      | sed 's|^BOOT-INF/classes/||; s|\.class$||; s|/|.|g' \
      | grep -v '\$' | LC_ALL=C sort -u
  )
  if [ -z "$JAR_FQCN" ]; then
    wn "jar 里没有 BOOT-INF/classes（不是 Spring Boot fat jar？），跳过幽灵类检查"
  else
    SRC_FQCN=$(
      {
        find mod-*/src/main/java -type f -name '*.java' 2>/dev/null \
          | sed 's|^mod-[a-z-]*/src/main/java/||; s|\.java$||; s|/|.|g'
        # 一个 .java 里可以有多个顶层类（如 MerchantWebConfig.java 里包私有的
        # MerchantAuthInterceptor），只按文件名推会把它误判成幽灵类 ⇒ 补抓顶层声明。
        # 2026-11-15 改：原来用 find|xargs awk，本机实测 awk 会被系统杀掉
        # （日志里只剩 "Broken pipe"/"Aborted"），于是「没扫到」被当成「源码里不存在」，
        # 报出 MerchantAuthInterceptor 幽灵类假 FAIL（坑 2026-11-15-02）。改用 python 抽取，
        # 崩溃时会打印 PYCLS_FAILED 让本节显式 FAIL，不再静默降级成假结论。
        PY3B="$(command -v python3 || command -v python || true)"
        if [ -n "$PY3B" ]; then
          "$PY3B" - <<'PYCLS' || echo 'PYCLS_FAILED'
import re, sys, glob
sys.stdout.reconfigure(newline='\n')   # Windows 默认 CRLF，会让 comm 的每一行都匹配不上
cls = re.compile(r'^(?:public[ \t]+|abstract[ \t]+|final[ \t]+|strictfp[ \t]+)*(?:@?interface|class|enum|record)[ \t]+([A-Za-z_$][A-Za-z0-9_$]*)', re.M)
pkg = re.compile(r'^[ \t]*package[ \t]+([A-Za-z0-9_.$]+)', re.M)
for f in glob.glob('mod-*/src/main/java/**/*.java', recursive=True):
    try:
        src = open(f, encoding='utf-8', errors='ignore').read()
    except OSError:
        continue
    m = pkg.search(src)
    p = m.group(1) if m else ''
    for n in cls.findall(src):
        print((p + '.' + n) if p else n)
PYCLS
        else
          echo 'PYCLS_FAILED'
        fi
      } | LC_ALL=C sort -u
    )
    if printf '%s\n' "$SRC_FQCN" | grep -qx 'PYCLS_FAILED'; then
      ng "3b 源码类清单抽取失败（python 不可用或崩溃）——不能当作「jar 无幽灵类」"
    else
      GHOST=$(comm -23 <(printf '%s\n' "$JAR_FQCN") <(printf '%s\n' "$SRC_FQCN") | sed '/^$/d')
      if [ -n "$GHOST" ]; then
        ng "jar 里有 $(printf '%s\n' "$GHOST" | wc -l | tr -d ' ') 个类在源码中不存在（产物残留或源码未提交）：
$(printf '%s\n' "$GHOST" | head -5 | sed 's/^/         /')"
      else
        ok "jar 内自有类全部有源码（$(printf '%s\n' "$JAR_FQCN" | wc -l | tr -d ' ') 个，已排除内部类）"
      fi
    fi
  fi
fi

# 跨模块同路径资源：fat jar 里 BOOT-INF/classes 先于 BOOT-INF/lib，
# 被遮蔽的那份成了死代码 —— 改了不生效，且页面看不出异常（坑 #231）。
# application*/bootstrap* 是各服务独立启动的配置，属正常重复，排除。
DUP_RES=$(find mod-*/src/main/resources -type f 2>/dev/null \
  | sed 's|^mod-[a-z-]*/src/main/resources/||' | LC_ALL=C sort | uniq -d \
  | grep -vE '^(application|bootstrap)' || true)
if [ -n "$DUP_RES" ]; then
  wn "跨模块同路径资源 $(printf '%s\n' "$DUP_RES" | wc -l | tr -d ' ') 组（fat jar 里只有 classes 那份生效，
         另一份怎么改都不影响线上）：$(printf '%s\n' "$DUP_RES" | head -6 | tr '\n' ' ')"
else
  ok "跨模块无重复资源路径"
fi

# ── 3c. 模板引用的静态资源必须真能取到（2026-11-09 chat.html 整页 JS 静默失效）──
sec "3c. 模板静态资源引用可达性"
# 为什么要有这一节：chat.html 用 @{/static/ai/js/ai-chat.js} 引脚本，但 MerchantWebConfig 只注册了
# /static/merchant/** 与 /static/vendor/**；/static/ai/** 会落到 classpath:/static/static/ai/（不存在）。
# 症状极隐蔽：未登录被兜底转登录页（302），登录后 404，页面照常显示、只有控制台红字，
# 于是「对话页的发送/上传/草稿卡全是死的」这件事一直没人发现（nginx 日志里 /static/ai 零命中）。
# 真实映射由 Spring Boot 默认 static-path-pattern=/** + classpath:/static/ 决定：文件在
# static/ai/js/x.js，URL 就是 /ai/js/x.js。实测 /ai/js/ai-chat.js = 200。
PYBIN="$(command -v python3 || command -v python || true)"
if [ -z "$PYBIN" ]; then
  wn "跳过：未找到 python，无法校验模板静态引用"
else
  SR_RAW="$("$PYBIN" - <<'PYREF'
import re, os, glob

ROOT = "mod-merchant/src/main/resources"
CFG = "mod-merchant/src/main/java/com/lenscabin/merchant/config/MerchantWebConfig.java"
if not os.path.exists(CFG):
    print("SKIP 没找到 MerchantWebConfig")
    raise SystemExit(0)

cfg = open(CFG, encoding="utf-8").read()
# 已显式注册的 /static/X/** → classpath 下的 static/X/ 目录
reg = {h: "static/%s/" % h for h in re.findall(r'"/static/([a-z0-9\-]+)/\*\*"', cfg)}
# 非通配的直接映射
direct = {
    "/merchant/merchant.css": "static/merchant/merchant.css",
    "/merchant/css/": "static/merchant/css/",
    "/merchant/js/": "static/merchant/js/",
}

EXT = ('.js', '.css', '.png', '.jpg', '.jpeg', '.svg', '.woff', '.woff2', '.ttf', '.ico', '.gif', '.webp')
bad, checked = [], 0

for f in glob.glob(ROOT + "/templates/**/*.html", recursive=True):
    try:
        src = open(f, encoding="utf-8", errors="replace").read()
    except OSError:
        continue
    src = re.sub(r'<!--.*?-->', '', src, flags=re.S)   # 注释里的引用不算（layout.html 有一处）
    for path in re.findall(r'@\{([^}]+)\}', src):
        p = path.split('(')[0].strip()
        if not p.lower().endswith(EXT):
            continue
        checked += 1
        rel = os.path.relpath(f, ROOT).replace("\\", "/")
        if p.startswith("/static/"):
            head = p[len("/static/"):].split("/")[0]
            if head not in reg:
                bad.append((rel, p, "前缀 /static/%s/ 未在 MerchantWebConfig 注册" % head))
                continue
            target = ROOT + "/" + reg[head] + p[len("/static/" + head + "/"):]
        elif p in direct:
            target = ROOT + "/" + direct[p]
        elif p.startswith("/merchant/css/") or p.startswith("/merchant/js/"):
            target = ROOT + "/static/merchant/" + p[len("/merchant/"):]
        else:
            # 默认 static-path-pattern=/** ⇒ URL /x/y.js 对应 classpath:/static/x/y.js
            target = ROOT + "/static/" + p.lstrip("/")
        if not os.path.exists(target):
            bad.append((rel, p, "文件不存在：%s" % target.replace(ROOT + "/", "")))

print("CHECKED %d" % checked)
for rel, p, why in bad:
    print("FAIL %s|%s|%s" % (rel, p, why))
PYREF
)"
  SR_ERR=$(printf '%s\n' "$SR_RAW" | grep '^FAIL ' || true)
  SR_N=$(printf '%s\n' "$SR_ERR" | grep -c '^FAIL ' || true)
  SR_CHK=$(printf '%s\n' "$SR_RAW" | sed -n 's/^CHECKED //p' | head -1)
  if printf '%s\n' "$SR_RAW" | grep -q '^SKIP '; then
    wn "跳过：没找到 MerchantWebConfig，无法判断已注册的静态前缀"
  elif ! printf '%s\n' "$SR_RAW" | grep -q '^CHECKED '; then
    # 同 3d：检查器崩了不等于模板没问题，不能让异常退出落进 PASS 分支
    ng "3c 检查器自身执行失败（未产出 CHECKED 行）——**不能当作模板引用没问题**"
    printf '%s\n' "$SR_RAW" | tail -6 | sed 's/^/     /'
  elif [ "${SR_N:-0}" -gt 0 ]; then
    ng "模板静态引用有 $SR_N 处取不到（引用的文件不在这条 URL 对应的 classpath 位置）"
    printf '%s\n' "$SR_ERR" | sed 's/^FAIL /     /' | sed 's/|/\n       → /'
    echo "     处理：URL 与 classpath 的对应关系是「文件 static/x/y.js ⇔ URL /x/y.js」，"
    echo "           /static/x/** 形式必须先在 MerchantWebConfig.addResourceHandlers 里注册。"
  else
    ok "模板静态引用全部可取到（$SR_CHK 处，含 .js/.css/字体/图标）"
  fi
fi

# ── 3d. App 分包（_app_v2/split）自洽性 ────────────────────────────────────
# 为什么要有这一节：App 端是静态站，不走 Thymeleaf，3c 那套 @{...} 校验完全覆盖不到。
# 而 App 端出过同类型的静默事故——2026-11-09 的 chat 页整页 JS 从未加载，就是「引用的
# URL 拿不到文件」但页面照常显示。静态站更危险：没有任何服务端渲染会替你报错。
# 本节只查两件**机器能判定**的事，不猜业务：
#   A. 页面 <script src>/<link href> 指向的文件真的在旁边（同目录相对路径）；
#   B. 前端 JS 调用的 /merchant/api/app/** 在 Java 里真有映射（类级 @RequestMapping + 方法级组合）。
# B 的意义：接口改了名、删了方法、或前端抄错路径，都不会在编译期报错，只会在用户点下去那一刻 404。
sec "3d. App 分包静态资源与接口可达性"
if [ ! -d "_app_v2/split" ]; then
  wn "跳过：没有 _app_v2/split 目录（App 端不在本工作区）"
else
  AP_RAW="$("${PYBIN:-python}" - <<'PYD' 2>&1
import re, os, glob, sys

SPLIT = "_app_v2/split"
SRC   = "_app_v2/split-src"
fail, checked_a, checked_b = [], 0, 0
skip_reason = None

# ---------- A. 页面静态资源可达 ----------
pages = sorted(glob.glob(SPLIT + "/*.html"))
if not pages:
    skip_reason = "SKIP split 目录里没有 html"
for f in pages:
    src = open(f, encoding="utf-8", errors="replace").read()
    # 属性值里可能带 ?v=20261109a 这类版本串，先整段抓出来再剥查询串；
    # 早一版要求 .js 后面紧跟双引号，于是 <script src="x.js?v=..."> 全部漏检（自查时被反证抓到）。
    for raw in re.findall(r'(?:src|href)\s*=\s*"([^"]+\.(?:js|css)(?:\?[^"]*)?)"', src):
        ref = re.split(r'[?#]', raw)[0]
        if re.match(r'^(?:https?:)?//', ref):
            continue
        checked_a += 1
        target = ref if os.path.isabs(ref) else os.path.join(os.path.dirname(f), ref)
        if not os.path.exists(target):
            fail.append("%s|%s|引用的文件不存在（相对 %s）" % (os.path.basename(f), ref, os.path.basename(f)))

# ---------- B. 前端接口 ⊆ 后端映射 ----------
def norm(p):
    p = re.sub(r'\$\{[^}]*\}', '{}', p)     # JS 模板串
    p = re.sub(r'\{[^}]*\}', '{}', p)       # Spring 路径变量
    return p.rstrip('/')

routes = set()
ctrl = glob.glob("mod-merchant/src/main/java/**/controller/*.java", recursive=True)
for f in ctrl:
    s = open(f, encoding="utf-8", errors="replace").read()
    classes = [(m.start(), m.group(1)) for m in re.finditer(r'\bclass\s+(\w+)', s)]
    if not classes:
        continue
    reqs = [(m.start(), m.group(1)) for m in re.finditer(
        r'@RequestMapping\(\s*(?:value\s*=\s*)?"([^"]*)"', s)]
    for m in re.finditer(r'@(?:Get|Post|Put|Delete|Patch)Mapping\(\s*(?:value\s*=\s*)?"([^"]*)"', s):
        pos, sub = m.start(), m.group(1)
        own = [c for c in classes if c[0] < pos]
        if not own:
            continue
        cpos = own[-1][0]
        pre = [r for r in reqs if r[0] < cpos]
        full = (pre[-1][1] if pre else "") + sub
        routes.add(norm(full))

front = set()
for f in glob.glob(SPLIT + "/*.js") + glob.glob(SRC + "/*.js"):
    s = open(f, encoding="utf-8", errors="replace").read()
    # 注释里也会写「数据源：GET /merchant/api/app/xxx」，那不是真的调用；
    # 不过滤注释会让「注释写了个不存在的接口」这种无害情况变成 FAIL（噪声），
    # 也会让「代码删了、注释还留着」的残留看起来像仍在调用。
    s = re.sub(r'/\*.*?\*/', '', s, flags=re.S)
    s = re.sub(r'(?<!:)//[^\n]*', '', s)             # (?<!:) 保住 https://
    for p in re.findall(r'/merchant/api/app[A-Za-z0-9/_\-{}$.]*', s):
        p = norm(p)
        if p and p != "/merchant/api/app":
            front.add(p)
if os.environ.get("AP_DEBUG"):
    print("FRONT %s" % " ".join(sorted(front)))
def hit(p):
    if p in routes:
        return True
    # 前端只写前缀、后半段拼接（如 customers/ + id）
    if any(r.startswith(p + "/") for r in routes):
        return True
    # 后端是 /{var} 结尾，前端把具体值写死了。**只认纯数字 id**：
    # 若放任何尾段都算命中，/customers/{} 会把 /staffx 这种拼错的路径一并吞掉，
    # 恰好把「前端抄错接口名」这个最该拦的情况漏掉（自查反证时踩到）。
    for r in routes:
        if r.endswith("/{}") and p.startswith(r[:-3] + "/"):
            if re.fullmatch(r"/\d+", p[len(r[:-3]):]):
                return True
    return False

unmatched = [p for p in sorted(front) if not hit(p)]
checked_b = len(front) - len(unmatched)

for p in unmatched:
    fail.append("api|%s|backend 无对应映射（前端调了但后端没有）" % p)

print("CHECKED %d %d" % (checked_a, checked_b))
print("ROUTES %d" % len(routes))
# fail 里是「类别|对象|原因」冒号分隔的整串，不要再解包成 3 个变量——
# 早一版写 for a,b,c in fail，字符串被按字符拆，直接 ValueError 崩在这里，
# 于是 FAIL 行一条都没输出，bash 侧 grep 计数为 0 ⇒ 判成 PASS（自己给自己发绿灯）。
for line in fail:
    print("FAIL " + line)
PYD
)"
  AP_N=$(printf '%s\n' "$AP_RAW" | grep -c '^FAIL ' || true)
  [ -n "${AP_DEBUG:-}" ] && { echo '[3d raw]'; printf '%s\n' "$AP_RAW"; echo '[/3d raw]'; }
  AP_A=$(printf '%s\n' "$AP_RAW" | sed -n 's/^CHECKED \([0-9]*\) .*/\1/p' | head -1)
  AP_B=$(printf '%s\n' "$AP_RAW" | sed -n 's/^CHECKED [0-9]* \([0-9]*\)/\1/p' | head -1)
  AP_R=$(printf '%s\n' "$AP_RAW" | sed -n 's/^ROUTES //p' | head -1)
  if printf '%s\n' "$AP_RAW" | grep -q '^SKIP '; then
    wn "跳过：$(printf '%s\n' "$AP_RAW" | sed -n 's/^SKIP //p' | head -1)"
  elif ! printf '%s\n' "$AP_RAW" | grep -q '^CHECKED '; then
    # 检查器自己崩了 ≠ App 没问题。没有 CHECKED 行说明脚本半路异常退出，
    # 这时 FAIL 行往往一条都没来得及打印，若按 AP_N=0 判 PASS 就是自己给自己发绿灯
    # （本节点开发时就踩过：for 解包 ValueError 崩在打印阶段，结果显示 PASS）。
    ng "3d 检查器自身执行失败（未产出 CHECKED 行）——**不能当作 App 没问题**"
    printf '%s\n' "$AP_RAW" | tail -6 | sed 's/^/     /'
  elif [ "${AP_N:-0}" -gt 0 ]; then
    ng "App 分包有 $AP_N 处不可达（静态资源引用 / 前端接口映射）"
    printf '%s\n' "$AP_RAW" | grep '^FAIL ' | sed 's/^FAIL /     /' | sed 's/|/\n       → /'
    echo "     处理：静态资源按相对路径就近放；接口路径以 Java 的「类级前缀 + 方法级路径」为准，"
    echo "           前端抄错/后端改名都不会在编译期报错，只会在用户点下去那一刻 404。"
  else
    ok "App 分包自洽：静态资源 $AP_A 处全部存在，前端接口 $AP_B 个全部有后端映射（后端共 $AP_R 条）"
  fi
fi

# ── 3e. 单元测试棘轮（2026-11-11）──────────────────────────────────────────
# 为什么不是「mvn test 非 0 就 FAIL」：实测 518 用例里有 65 条历史失效
# （MockMvc 路径 404 / Spring 上下文加载失败 / token 长度断言过期），分布在 site-api 与 admin。
# 直接 FAIL>0 会把发版永久卡死；全忽略又等于没接。故真跑测试、允许基线内失败，
# 任何新增失败、报告缺失/过期、检查器异常一律否决。修好一条就从基线删一行。
sec "3e. 单元测试棘轮"
if [ "$CHANGE_TYPE" = "db" ]; then
  wn "纯库变更，跳过单测"
else
  GATE_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
  MVN_BIN="${MVN_BIN:-mvn}"
  if ! command -v "$MVN_BIN" >/dev/null 2>&1 && [ ! -x "$MVN_BIN" ]; then
    for _m in /d/devtools/apache-maven-*/bin/mvn /c/devtools/apache-maven-*/bin/mvn /opt/maven/bin/mvn; do
      [ -x "$_m" ] && MVN_BIN="$_m" && break
    done
  fi
  # 2027-01-02 坑：Git Bash 下 JAVA_HOME 常未设/失效，mvn 启动即退出 1，
  # 日志只有一句 "The JAVA_HOME environment variable is not defined correctly"；
  # 若仅 WARN 会拿旧 surefire 报告放行（fail-open 假绿灯）。先自动探测合法 JDK。
  _jh_valid() {
    [ -n "${1:-}" ] || return 1
    local _u; _u="$(cygpath -u "$1" 2>/dev/null || echo "$1")"
    [ -x "$_u/bin/java" ]
  }
  if ! _jh_valid "${JAVA_HOME:-}"; then
    for _jh in "${JAVA_HOME:-}" /c/Users/Alan-su/devtools/jdk-17.0.21.1+2 \
               /d/devtools/jdk /c/devtools/jdk* /opt/jdk*; do
      if _jh_valid "$_jh"; then
        export JAVA_HOME="$_jh"
        ok "3e 自动探测 JAVA_HOME=$JAVA_HOME"
        break
      fi
    done
  fi
  if command -v "$MVN_BIN" >/dev/null 2>&1 || [ -x "$MVN_BIN" ]; then
    TEST_LOG="${TMPDIR:-/tmp}/lenscabin-predeploy-test.log"
    echo "  执行 $MVN_BIN -B -fae test（全模块跑完，约 4 分钟；日志 $TEST_LOG）"
    # -fae 必须带：默认遇到第一个模块测试失败就把后续模块全 SKIP，
    # 新增失败若落在被跳过的模块里，棘轮会漏报（等于给自己发绿灯）。
    ( cd "$GATE_ROOT" && "$MVN_BIN" -B -fae test -DskipTests=false ) > "$TEST_LOG" 2>&1
    TEST_EXIT=$?
    if grep -qE 'COMPILATION ERROR|maven-compiler-plugin.*FAILURE|Failed to execute goal .*maven-compiler-plugin' "$TEST_LOG" 2>/dev/null; then
      ng "3e mvn 编译失败（不是测试失败），禁止发版；日志尾部："
      tail -8 "$TEST_LOG" | sed 's/^/     /'
    fi
    if [ "$TEST_EXIT" -ne 0 ]; then
      # mvn 根本没启动 ≠ 测试基线失败：必须 fail-closed，禁止拿旧报告放行。
      if grep -qE 'The JAVA_HOME environment variable is not defined correctly|Unable to find a valid Java|command not found|Could not find or load main class' "$TEST_LOG" 2>/dev/null; then
        ng "3e mvn 启动环境失败（退出码 $TEST_EXIT），禁止拿旧 surefire 报告放行；日志尾部："
        tail -8 "$TEST_LOG" | sed 's/^/     /'
      else
        wn "mvn test 退出码 $TEST_EXIT（含基线内存量失败，交由棘轮判定是否新增）"
      fi
    fi
    TG_RAW="$(python3 "$GATE_ROOT/scripts/check-test-gate.py" --root "$GATE_ROOT" 2>&1)"
    TG_EXIT=$?
    if ! printf '%s\n' "$TG_RAW" | grep -q '^SUMMARY '; then
      # 检查器自己崩了 ≠ 测试没问题（3c/3d 都踩过「没输出 FAIL 就判 PASS」的坑）
      ng "3e 检查器自身未产出 SUMMARY 行——不能当作测试通过"
      printf '%s\n' "$TG_RAW" | tail -8 | sed 's/^/     /'
    elif [ "$TG_EXIT" -ne 0 ]; then
      TG_N=$(printf '%s\n' "$TG_RAW" | grep -c '^FAIL ' || true)
      ng "3e 单测棘轮否决：$TG_N 条异常（新增失败 / 报告问题）"
      printf '%s\n' "$TG_RAW" | grep -E '^(FAIL|RESULT) ' | sed 's/^/     /'
    else
      ok "$(printf '%s\n' "$TG_RAW" | grep '^SUMMARY ' | head -1)"
      printf '%s\n' "$TG_RAW" | grep -E '^(RESULT|FIXED) ' | sed 's/^/     /'
    fi
  else
    ng "3e 找不到 mvn（可用 MVN_BIN=/path/to/mvn 指定），单测闸门无法执行"
  fi
fi

# ── 3f. 金额单位确定性断言（2026-11-11）────────────────────────────────────
# tryon.js 曾把「分」当「元」直接 toFixed(0)，¥358 显示成 ¥35800。
# 单位换算必须是纯函数 + 显式规则 + 可复跑断言，不能靠人肉看代码；
# 检查器异常 / 无输出同样按失败处理，避免「没报错就当通过」。
sec "3f. 金额单位确定性断言"
GATE_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
MONEY_RAW="$(node "$GATE_ROOT/scripts/check-money-units.js" 2>&1)"
MONEY_EXIT=$?
if [ "$MONEY_EXIT" -ne 0 ] || ! printf '%s\n' "$MONEY_RAW" | grep -q '^MONEY_OK '; then
  ng "3f 金额单位断言失败（检查器异常也按失败处理）"
  printf '%s\n' "$MONEY_RAW" | sed 's/^/     /'
else
  ok "$MONEY_RAW"
fi

# ── 4. 生产现状与备份（§5.2 步骤 3）────────────────────────────────────────
sec "4. 生产现状"
# 先探连通性：连不上时后面的 ls/systemctl 全返回空串，会把「没连上」显示成
# 「jar 不存在 / 服务没起」，把人带去查错方向（坑 #179）。空值 ≠ 否定值。
if rsh "true" >/dev/null 2>&1; then
  SKIP_REMOTE=0
else
  SKIP_REMOTE=1
  ng "SSH 登录失败（$SSH_HOST）：第 4/7/8 节的远端检查**全部跳过**。
         这是「没连上」，不是「生产缺东西」—— 别按「jar 不存在/服务没起」去查。
         排查顺序：ssh -v $SSH_HOST true → 看 ~/.ssh/config 的 IdentityFile
         → ssh-keygen -lf /root/.ssh/authorized_keys 比对服务器认可的指纹（坑 #178）"
fi

if [ "$SKIP_REMOTE" = 1 ]; then
  wn "跳过：生产 jar 与回滚点未取得（未连通）"
elif ! rsh "test -f $JAR_REMOTE"; then
  ng "生产 jar 不存在：$JAR_REMOTE（路径写错了？）"
else
  R_SHA=$(rsh "sha256sum $JAR_REMOTE | awk '{print \$1}'" 2>/dev/null | tr -d '\r')
  R_TS=$(rsh "stat -c %y $JAR_REMOTE" 2>/dev/null | tr -d '\r')
  ok "生产 jar sha256=$R_SHA mtime=$R_TS"
  if [ "$CHANGE_TYPE" != "db" ] && [ "${L_SHA:-}" = "$R_SHA" ]; then
    wn "本地与生产 jar 完全相同 —— 确认你真的要发（还是忘了重新构建？）"
  fi
fi

if [ "$SKIP_REMOTE" = 1 ]; then
  BK=""
else
  # 回滚点必须按实际发布的 jar 推导（坑 #211：曾硬编码 mod-merchant，发 admin 时显示错备份）
  JAR_BASE=$(basename "$JAR_REMOTE")
  BK=$(rsh "ls -1t /opt/lenscabin/backup/${JAR_BASE}.* 2>/dev/null | head -1" 2>/dev/null | tr -d '\r')
fi
if [ -n "${BK:-}" ]; then
  ok "可用的 jar 回滚点：$BK"
elif [ "$SKIP_REMOTE" = 0 ]; then
  ng "找不到任何 jar 备份（/opt/lenscabin/backup/$(basename "$JAR_REMOTE").*），回滚无路"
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
if [ "$SKIP_REMOTE" = 1 ]; then
  wn "跳过：Agent 依赖表结构未取得（未连通）"
elif [ "$CHANGE_TYPE" = "db" ]; then
  ok "CHANGE_TYPE=db，跳过"
else
  T=$(rsh "mysql --defaults-file=/root/.my.cnf -N -B -e \"select count(*) from information_schema.tables where table_schema='${DB_NAME}' and table_name='lc_agent_state';\"" 2>/dev/null | tr -d '\r')
  C=$(rsh "mysql --defaults-file=/root/.my.cnf -N -B -e \"select count(*) from information_schema.columns where table_schema='${DB_NAME}' and table_name='lc_agent_task' and column_name='parent_id';\"" 2>/dev/null | tr -d '\r')
  [ "${T:-0}" = "1" ] && ok "lc_agent_state 存在" || wn "lc_agent_state 不存在（应用启动时会自建，但建议预置）"
  [ "${C:-0}" = "1" ] && ok "lc_agent_task.parent_id 存在" || wn "parent_id 不存在（ddl-auto=update 会自动加）"
fi

# ── 8. 服务健康基线 ───────────────────────────────────────────────────────
sec "8. 服务健康基线"
if [ "$SKIP_REMOTE" = 1 ]; then
  wn "跳过：服务健康基线未取得（未连通）"
else
  ACT=$(rsh "systemctl is-active $SERVICE" 2>/dev/null | tr -d '\r')
  if [ -z "${ACT:-}" ]; then
    ng "$SERVICE 状态查询返回空（既不是 active 也不是 inactive）—— 先确认 SSH 与 unit 名，别当成服务挂了"
  elif [ "$ACT" = "active" ]; then
    ok "$SERVICE 当前 active"
  else
    ng "$SERVICE 当前不是 active（$ACT），先查清再发版"
  fi
  NR=$(rsh "systemctl show -p NRestarts --value $SERVICE" 2>/dev/null | tr -d '\r')
  ok "NRestarts=${NR:-?}（发版前基线，发版后应仍为 0）"
fi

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
