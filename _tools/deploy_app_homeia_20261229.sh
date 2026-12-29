#!/usr/bin/env bash
# 店员端 App 工作台首页信息架构重做 + 接真实营销数据 —— 发布脚本 2026-12-29
# （LC-APP-HOME-IA-1229）
#
# 改的东西：
#   1. home.html        重排 s-home 屏：今日必办 → 经营概览（雷达+渠道合一）→ 营销活动 → 快捷动作
#                       删除写死的营销演示数据（依视路 ¥169 等 4 行）与无接口的
#                       「待我审批」「内容与到店」两段；引入 page-home-mkt.js
#   2. page-home-mkt.js 新增：接 GET /merchant/api/app/marketing/activities 渲染真实营销活动
#   3. page-home.js    退役「按分组标题文字隐藏演示段」机制；radarEm 兼容新旧标题；
#                       今日待办改插到「快捷动作」宫格之后
#   4. home-v3.css     补 .mkrow/.mksec-hd/.mkempty（真实营销行）与 .viz-hd（渠道小标题）样式；
#                       移除 .quick / .ledger.kpi4 的 display:!important（会盖掉 JS 的内联 display:none）
#
# 不改：app-split.css / skin-ybg.css / native.css 等共享层（12 个页面共用）
#
# 用法：
#   bash _tools/deploy_app_homeia_20261229.sh            # 预演
#   bash _tools/deploy_app_homeia_20261229.sh --apply    # 真正发布（先备份）
#   bash _tools/deploy_app_homeia_20261229.sh --rollback # 用本次备份还原
set -uo pipefail

HOST="tycloud"
DST="/www/wwwroot/lenscabin.com/storeapp"
BAK="$DST/_bak_20261229ia"
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
LIVE="$ROOT/_app_v2/_live"
LIVEJS="$ROOT/_app_v2/_live_js"
MODE="${1:-dry}"

say() { printf '%s\n' "$*"; }
die() { printf 'ERROR: %s\n' "$*" >&2; exit 1; }

[ -f "$LIVE/home.html" ] || die "找不到 $LIVE/home.html"
[ -f "$LIVE/home-v3.css" ] || die "找不到 $LIVE/home-v3.css"
[ -f "$LIVEJS/page-home.js" ] || die "找不到 $LIVEJS/page-home.js"
[ -f "$LIVEJS/page-home-mkt.js" ] || die "找不到 $LIVEJS/page-home-mkt.js"

say "== 本地预检 =="
grep -q "page-home-mkt.js?v=" "$LIVE/home.html" || die "home.html 未引入 page-home-mkt.js"
grep -q "<b>今日必办</b>" "$LIVE/home.html" || die "home.html 未做信息架构重排"
grep -q "<b>经营概览</b>" "$LIVE/home.html" || die "home.html 缺「经营概览」段"
grep -q "marketingActivities" "$LIVEJS/page-home-mkt.js" || die "营销脚本未接真实接口"
grep -q "var DEMO =" "$LIVEJS/page-home.js" && die "旧的 DEMO 隐藏机制未退役"
# 假数据必须清零 —— 必须剥离 HTML 注释再判：
# 架构说明注释里会写「原「依视路 ¥169 …」等 4 行」用于交代来历，那是说明文字不是数据。
CLEAN="$(sed '/<!--/,/-->/d' "$LIVE/home.html")"
for fake in "依视路" "学生配镜套餐" "满 800 减 100"; do
  grep -q "$fake" <<<"$CLEAN" && die "home.html 仍残留演示数据: $fake"
done
# display:!important 回归防护 —— 先剥离 CSS 注释再判：
# 注释里会写「不写 display:!important，否则…」用于交代事故来历，那是说明文字不是声明。
CSSCLEAN="$(sed '/\/\*/,/\*\//d' "$LIVE/home-v3.css")"
if grep -A 4 '#s-home .quick{' <<<"$CSSCLEAN" | grep -q 'display:'; then
  die ".quick 仍有 display:!important（会盖掉 JS 的内联 display:none）"
fi
node --check "$LIVEJS/page-home.js" || die "page-home.js 语法错误"
node --check "$LIVEJS/page-home-mkt.js" || die "page-home-mkt.js 语法错误"
say "  结构、接口、假数据清零、display 回归防护、JS 语法 —— 全部通过"

say "== 连线检查 =="
ssh -o ConnectTimeout=15 -o BatchMode=yes "$HOST" "test -d $DST" || die "连不上 $HOST 或目录不存在"
say "  $HOST:$DST 可达"

if [ "$MODE" = "--rollback" ]; then
  say "== 回滚 =="
  ssh -o ConnectTimeout=30 "$HOST" "set -e; test -d $BAK || exit 9; cp -f $BAK/home.html $BAK/home-v3.css $BAK/page-home.js $DST/; rm -f $DST/page-home-mkt.js; chown -R www:www $DST; ls -l $DST/home.html"
  say "已用 $BAK 还原。"
  exit $?
fi

say "== 将推送 =="
say "  home.html         信息架构重排（删假数据、删无接口段、引入新脚本）"
say "  home-v3.css       营销行/渠道小标题样式 + display 回归修复"
say "  page-home.js      退役 DEMO 隐藏、radarEm 兼容、待办插入锚点"
say "  page-home-mkt.js  新增：真实营销活动"

if [ "$MODE" != "--apply" ]; then
  say ""
  say "（预演结束。确认后加 --apply 执行；线上会先备份到 $BAK）"
  exit 0
fi

say "== 1/4 线上备份 → $BAK =="
ssh -o ConnectTimeout=30 "$HOST" "set -e; mkdir -p $BAK; cd $DST; cp -a home.html home-v3.css page-home.js $BAK/; [ -f page-home-mkt.js ] && cp -a page-home-mkt.js $BAK/ || true; ls -l $BAK"

say "== 2/4 上传 =="
( cd "$LIVE" && tar cf - home.html home-v3.css ) \
  | ssh -o ConnectTimeout=60 "$HOST" "set -e; tar xf - -C $DST"
( cd "$LIVEJS" && tar cf - page-home.js page-home-mkt.js ) \
  | ssh -o ConnectTimeout=60 "$HOST" "set -e; tar xf - -C $DST"
ssh -o ConnectTimeout=30 "$HOST" "chown -R www:www $DST; echo uploaded"

say "== 3/4 线上校验 =="
ssh -o ConnectTimeout=30 "$HOST" "cd $DST
  echo -n '今日必办: '; grep -c '<b>今日必办</b>' home.html
  echo -n '经营概览: '; grep -c '<b>经营概览</b>' home.html
  echo -n '残留依视路: '; grep -c '依视路' home.html || true
  echo -n 'page-home-mkt.js 行数: '; wc -l < page-home-mkt.js
  echo -n 'page-home.js DEMO 残留: '; grep -c 'var DEMO =' page-home.js || true
  echo -n '共享层 app-split.css md5: '; md5sum app-split.css | cut -d' ' -f1
  echo -n 'skin-ybg.css md5: '; md5sum skin-ybg.css | cut -d' ' -f1"

say "== 4/4 HTTP 校验 =="
curl -sS -o /dev/null -w 'home.html        -> %{http_code}\n' "https://lenscabin.com/storeapp/home.html"
curl -sS -o /dev/null -w 'home-v3.css      -> %{http_code}\n' "https://lenscabin.com/storeapp/home-v3.css"
curl -sS -o /dev/null -w 'page-home-mkt.js -> %{http_code}\n' "https://lenscabin.com/storeapp/page-home-mkt.js"

say ""
say "发布完成。回滚：bash _tools/deploy_app_homeia_20261229.sh --rollback"
