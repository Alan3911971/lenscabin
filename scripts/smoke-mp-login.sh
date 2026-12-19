#!/usr/bin/env bash
# =============================================================================
# 公众号验证码登录 · 冒烟探测脚本（默认 dry-run，只读）
#
# 背景：docs/公众号验证码登录_交接文档_v1.md + docs/公众号验证码登录_第二轮验收清单_v1.md
#
# 设计原则（重要）：
#   1. 默认只做**只读**探测（GET），打的是线上或预发的同一套接口，不改任何数据。
#   2. /mp/send、/mp/login 会写 lc_mp_login_code 并真的往公众号推消息，
#      所以这里**只打印 curl 文本，绝不默认执行**。
#      确实要跑，必须显式 EXECUTE_WRITE=1 且自己填 PHONE / CODE。
#   3. /auth/sms/send 探针默认也**不发送**：生产若仍是旧代码，那个 POST 会在 JVM 内存里
#      种一条 5 分钟有效的测试码（历史实现是 TEST_SMS_CODE="123456"），等于「只读冒烟」
#      顺手在生产开了个后门窗口。要真发必须 WANT_SMS_PROBE=1（再叠 EXECUTE_WRITE=1），
#      **仅限预发环境或已确认短信通道彻底停用的环境**。
#   4. 脚本不部署、不连数据库、不碰文件，随时可反复跑。
#
# 用法：
#   bash scripts/smoke-mp-login.sh                              # 默认：只读 3 项探测
#   BASE=https://sj.lenscabin.com bash scripts/smoke-mp-login.sh # 换环境
#   bash scripts/smoke-mp-login.sh --write                      # 额外打印写接口 curl（仍不执行）
#   EXECUTE_WRITE=1 PHONE=13800138000 bash scripts/smoke-mp-login.sh --write
#                                                               # 真的发一条码（写库 + 推送，谨慎）
#   WANT_SMS_PROBE=1 EXECUTE_WRITE=1 bash scripts/smoke-mp-login.sh
#                                                               # 真的探测 /auth/sms/send（只在预发/已停用短信的环境）
#
# 退出码：0 = 只读探测全部符合预期；1 = 有 FAIL 或网络失败
# =============================================================================
set -uo pipefail

BASE="${BASE:-https://lenscabin.com}"
STORE_ID="${STORE_ID:-1}"
EXECUTE_WRITE="${EXECUTE_WRITE:-0}"   # 1 = 真的执行写接口（默认绝不）
PHONE="${PHONE:-}"                    # 写接口用；EXECUTE_WRITE=1 时必填
CODE="${CODE:-}"                      # 登录探测用；EXECUTE_WRITE=1 时必填
WANT_SMS_PROBE="${WANT_SMS_PROBE:-0}" # 1 = 真的 POST /auth/sms/send（会种测试码，默认绝不）

WANT_WRITE=0
for arg in "$@"; do
  case "$arg" in
    --write|--include-write) WANT_WRITE=1 ;;
    -h|--help) awk 'NR==1{next} /^set -uo pipefail/{exit} {print}' "$0"; exit 0 ;;
    *) echo "未知参数：$arg（可用：--write / --help）"; exit 2 ;;
  esac
done

FAIL=0
PASS=0
TMPDIR_SMOKE="$(mktemp -d)"
cleanup() { [ -n "${TMPDIR_SMOKE:-}" ] && [ -d "$TMPDIR_SMOKE" ] && rm -rf "$TMPDIR_SMOKE" 2>/dev/null; return 0; }
trap cleanup EXIT

ok()  { printf '  [PASS] %s\n' "$*"; PASS=$((PASS + 1)); }
ng()  { printf '  [FAIL] %s\n' "$*"; FAIL=$((FAIL + 1)); }
sec() { printf '\n== %s ==\n' "$*"; }
info(){ printf '  [INFO] %s\n' "$*"; }

# http_get <url> <outfile>  → 回显状态码（网络失败回 000）
http_get() {
  local url="$1" out="$2" code
  if code=$(curl -sS -o "$out" -w '%{http_code}' --max-time 20 -H 'Accept: application/json' "$url" 2>"$out.err"); then
    printf '%s' "$code"
  else
    printf '000'
  fi
}

echo "==================================================================="
echo " 公众号验证码登录 · 冒烟探测  BASE=$BASE  storeId=$STORE_ID"
echo " 写接口：$([ "$EXECUTE_WRITE" = "1" ] && echo '会真的执行（EXECUTE_WRITE=1）' || echo '只打印不执行（dry-run）')"
echo " 短信探针：$([ "$WANT_SMS_PROBE" = "1" ] && echo '已允许（WANT_SMS_PROBE=1）' || echo '只打印不发送（默认）')"
echo " $(date '+%Y-%m-%d %H:%M:%S %a')"
echo "==================================================================="

# ── 1. merchant 回调：GET 不带 signature 参数，应 400 ───────────────────────
sec "1. GET /merchant/api/wx/callback?storeId=$STORE_ID 无参 → 期望 400"
CB_NOARG="$BASE/merchant/api/wx/callback?storeId=$STORE_ID"
code=$(http_get "$CB_NOARG" "$TMPDIR_SMOKE/cb_noarg.txt")
if [ "$code" = "400" ]; then
  ok "返回 400（缺 signature/timestamp/nonce/echostr，符合预期）"
else
  ng "返回 $code，期望 400。body: $(head -c 200 "$TMPDIR_SMOKE/cb_noarg.txt" 2>/dev/null)"
fi

# ── 2. merchant 回调：带错误签名，应 verify failed ─────────────────────────
sec "2. GET /merchant/api/wx/callback 错签名 → 期望 verify failed"
CB_BADSIG="$BASE/merchant/api/wx/callback?storeId=$STORE_ID&signature=deadbeef&timestamp=1700000000&nonce=smoke&echostr=hello"
code=$(http_get "$CB_BADSIG" "$TMPDIR_SMOKE/cb_badsig.txt")
body=$(cat "$TMPDIR_SMOKE/cb_badsig.txt" 2>/dev/null || true)
if [ "$code" = "200" ] && printf '%s' "$body" | grep -q 'verify failed'; then
  ok "返回 verify failed（验签生效，业务未执行）"
elif printf '%s' "$body" | grep -q 'verify failed'; then
  ok "返回 verify failed（HTTP $code，验签生效）"
else
  ng "未拿到 verify failed（HTTP $code）。body: $(printf '%s' "$body" | head -c 200)"
  info "若这里返回了 echostr 原文，说明该门店没配 mp_token，验签被跳过——属于已知取舍，见交接文档 §10"
fi

# ── 3. /mp/poll 空态：应「没有待处理的登录请求」 ────────────────────────────
sec "3. GET /api/v1/auth/mp/poll?storeId=$STORE_ID → 期望「没有待处理的登录请求」"
POLL_URL="$BASE/api/v1/auth/mp/poll?storeId=$STORE_ID"
code=$(http_get "$POLL_URL" "$TMPDIR_SMOKE/poll.txt")
body=$(cat "$TMPDIR_SMOKE/poll.txt" 2>/dev/null || true)
if printf '%s' "$body" | grep -q '没有待处理的登录请求'; then
  ok "返回「没有待处理的登录请求」（site-api 可达，WxMpLoginService.poll 正常）"
elif printf '%s' "$body" | grep -q '找不到门店'; then
  ng "返回「找不到门店」——storeId=$STORE_ID 未配置或参数没生效"
elif [ "$code" = "404" ] || printf '%s' "$body" | grep -q '请求不合法'; then
  # 这条 FAIL 是「环境还没上新 jar」的信号，不是代码缺陷。发版后必须变 PASS。
  ng "端点不存在（HTTP $code）——/api/v1/auth/mp/poll 还没部署，或网关把请求打到了别的服务"
  info "这是发版前的正常状态：新 site-api jar 上线后本项应返回「没有待处理的登录请求」。可拿它当「jar 到底落地没有」的探针"
else
  ng "未拿到期望文案（HTTP $code）。body: $(printf '%s' "$body" | head -c 200)"
fi

# ── 4. 旧短信端点：期望 smsDisabled=true（默认只打印，不发） ────────────────
# 为什么默认不发：生产若还是旧代码，这个 POST 会在 JVM 内存里种一条 5 分钟有效的
# 测试码（历史实现 TEST_SMS_CODE="123456"），等于「只读冒烟」顺手开了个后门窗口。
sec "4. POST /api/v1/auth/sms/send → 期望 smsDisabled=true / useMp=true（默认只打印）"
SMS_URL="$BASE/api/v1/auth/sms/send"
SMS_CURL="curl -sS -X POST '$SMS_URL' -H 'Content-Type: application/json' -d '{\"phone\":\"13800138000\"}'"

if [ "$WANT_SMS_PROBE" = "1" ] && [ "$EXECUTE_WRITE" = "1" ]; then
  info "WANT_SMS_PROBE=1 + EXECUTE_WRITE=1，真的发这一次 POST（仅限预发/短信已停用环境）"
  sms_body=$(curl -sS --max-time 20 -X POST "$SMS_URL" \
    -H 'Content-Type: application/json' \
    -d '{"phone":"13800138000"}' 2>"$TMPDIR_SMOKE/sms.err" || true)
  if printf '%s' "$sms_body" | grep -q '"smsDisabled":true' && printf '%s' "$sms_body" | grep -q '"useMp":true'; then
    ok "短信通道已停用（smsDisabled=true, useMp=true）"
  else
    ng "未拿到停用标记。body: $(printf '%s' "$sms_body" | head -c 200)"
  fi
else
  printf '  # 期望返回 {"success":false,"smsDisabled":true,"useMp":true,...}\n  %s\n' "$SMS_CURL"
  if [ "$WANT_SMS_PROBE" = "1" ]; then
    info "已设 WANT_SMS_PROBE=1 但 EXECUTE_WRITE≠1，仍然不发送（双闸门）"
  else
    info "仅打印，未发送。该 POST 在旧版生产上会种一条测试码；确需探测请 WANT_SMS_PROBE=1 EXECUTE_WRITE=1（只在预发）"
  fi
fi

# ── 5. 写接口：只打印，不执行 ──────────────────────────────────────────────
sec "5. 写接口（会写 lc_mp_login_code 并真的推消息）——默认只打印，不执行"

SEND_CURL="curl -sS -X POST '$BASE/api/v1/auth/mp/send' -H 'Content-Type: application/json' -d '{\"phone\":\"<PHONE>\",\"storeId\":$STORE_ID}'"
LOGIN_CURL="curl -sS -X POST '$BASE/api/v1/auth/mp/login' -H 'Content-Type: application/json' -d '{\"phone\":\"<PHONE>\",\"code\":\"<CODE>\",\"storeId\":$STORE_ID}'"

printf '  # 发码（needQr=false 表示已关注；true 表示返回二维码，需扫码关注）\n  %s\n' "$SEND_CURL"
printf '  # 校验登录（成功后记录转 USED，立即可复用性消失）\n  %s\n' "$LOGIN_CURL"

if [ "$WANT_WRITE" = "0" ] && [ "$EXECUTE_WRITE" != "1" ]; then
  info "以上仅打印。要执行请加 --write 并设置 EXECUTE_WRITE=1 PHONE=... （登录还需 CODE=...）"
elif [ "$EXECUTE_WRITE" != "1" ]; then
  info "已加 --write，但 EXECUTE_WRITE≠1，仍然不执行（双闸门，防止手滑）"
else
  if [ -z "$PHONE" ]; then
    ng "EXECUTE_WRITE=1 但没给 PHONE，拒绝发码"
  else
    info "EXECUTE_WRITE=1，开始真的发码 phone=$PHONE storeId=$STORE_ID"
    send_body=$(curl -sS --max-time 30 -X POST "$BASE/api/v1/auth/mp/send" \
      -H 'Content-Type: application/json' \
      -d "{\"phone\":\"$PHONE\",\"storeId\":$STORE_ID}" 2>"$TMPDIR_SMOKE/w_send.err" || true)
    printf '  send 响应: %s\n' "$(printf '%s' "$send_body" | head -c 400)"
    if printf '%s' "$send_body" | grep -q '"success":true'; then
      ok "发码接口返回 success=true（已写库，注意 60 秒内不能重发）"
    else
      ng "发码接口未返回 success=true"
    fi
    if [ -n "$CODE" ]; then
      login_body=$(curl -sS --max-time 30 -X POST "$BASE/api/v1/auth/mp/login" \
        -H 'Content-Type: application/json' \
        -d "{\"phone\":\"$PHONE\",\"code\":\"$CODE\",\"storeId\":$STORE_ID}" 2>"$TMPDIR_SMOKE/w_login.err" || true)
      printf '  login 响应: %s\n' "$(printf '%s' "$login_body" | head -c 400)"
      if printf '%s' "$login_body" | grep -q '"token"'; then
        ok "登录接口签发了 token"
      else
        ng "登录接口未返回 token"
      fi
    else
      info "未提供 CODE，跳过登录写探测"
    fi
  fi
fi

echo ""
echo "==================================================================="
printf ' 结果：PASS=%d FAIL=%d\n' "$PASS" "$FAIL"
echo "==================================================================="
[ "$FAIL" -eq 0 ] || exit 1
exit 0
