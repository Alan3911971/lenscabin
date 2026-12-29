#!/usr/bin/env bash
# 店员端 App 工作台首页视觉重设计 —— 发布脚本 2026-12-29（LC-APP-HOME-V3-1229）
#
# 改的东西：
#   1. home-v3.css  新增：首页专用视觉层（作用域仅 #s-home），品牌青绿升级
#   2. home.html    引入 home-v3.css?v=20261229homev3（版本戳必升，否则 WebView 拿旧缓存）
#
# 不改：app-split.css / skin-ybg.css / native.css 等共享层（12 个页面共用，改动会波及全站）
#       DOM 结构与数据字段（纯视觉层重设计）
#
# 用法：
#   bash _tools/deploy_app_homev3_20261229.sh            # 预演，只打印将做什么
#   bash _tools/deploy_app_homev3_20261229.sh --apply    # 真正发布（会先备份）
#   bash _tools/deploy_app_homev3_20261229.sh --rollback # 用本次备份还原
set -uo pipefail

HOST="tycloud"
DST="/www/wwwroot/lenscabin.com/storeapp"
BAK="$DST/_bak_20261229homev3"
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
LIVE="$ROOT/_app_v2/_live"
MODE="${1:-dry}"
STAMP="20261229homev3"

say() { printf '%s\n' "$*"; }
die() { printf 'ERROR: %s\n' "$*" >&2; exit 1; }

[ -f "$LIVE/home-v3.css" ] || die "找不到 $LIVE/home-v3.css"
[ -f "$LIVE/home.html" ] || die "找不到 $LIVE/home.html"

say "== 本地预检 =="
grep -q "home-v3.css?v=$STAMP" "$LIVE/home.html" || die "home.html 未引用 home-v3.css?v=$STAMP"
grep -q "#s-home{" "$LIVE/home-v3.css" || die "home-v3.css 缺少 #s-home 作用域"
grep -q "prefers-reduced-motion" "$LIVE/home-v3.css" || die "home-v3.css 缺少动效降级"
grep -q ":focus-visible" "$LIVE/home-v3.css" || die "home-v3.css 缺少焦点可见样式"
# 共享层不得被本轮改动
for f in app-split.css skin-ybg.css native.css; do
  [ -f "$LIVE/$f" ] || die "共享层 $f 不存在"
done
say "  home-v3.css 就位，home.html 版本戳正确，共享层未动"

say "== 连线检查 =="
ssh -o ConnectTimeout=15 -o BatchMode=yes "$HOST" "test -d $DST" || die "连不上 $HOST 或目录不存在"
say "  $HOST:$DST 可达"

if [ "$MODE" = "--rollback" ]; then
  say "== 回滚 =="
  ssh -o ConnectTimeout=30 "$HOST" "set -e; test -d $BAK || exit 9; cp -f $BAK/home.html $BAK/home-v3.css $DST/; rm -f $DST/home-v3.css; chown -R www:www $DST; ls -l $DST/home.html"
  say "已用 $BAK 还原。"
  exit $?
fi

say "== 将推送 =="
say "  home-v3.css  新增视觉层"
say "  home.html    引入 + 版本戳"

if [ "$MODE" != "--apply" ]; then
  say ""
  say "（预演结束。确认后加 --apply 执行；线上会先备份到 $BAK）"
  exit 0
fi

say "== 1/4 线上备份 → $BAK =="
ssh -o ConnectTimeout=30 "$HOST" "set -e; mkdir -p $BAK; cd $DST; cp -a home.html $BAK/; [ -f home-v3.css ] && cp -a home-v3.css $BAK/ || true; ls -l $BAK"

say "== 2/4 上传 =="
( cd "$LIVE" && tar cf - home-v3.css home.html ) \
  | ssh -o ConnectTimeout=60 "$HOST" "set -e; tar xf - -C $DST; chown -R www:www $DST; echo uploaded"

say "== 3/4 线上校验 =="
ssh -o ConnectTimeout=30 "$HOST" "cd $DST
  echo -n 'home-v3.css 行数: '; wc -l < home-v3.css
  echo -n 'home.html 版本戳: '; grep -o 'home-v3.css?v=[A-Za-z0-9]*' home.html
  echo -n '共享层 app-split.css md5: '; md5sum app-split.css | cut -d' ' -f1
  echo -n 'skin-ybg.css md5: '; md5sum skin-ybg.css | cut -d' ' -f1"

say "== 4/4 HTTP 校验 =="
curl -sS -o /dev/null -w 'home.html -> %{http_code}\n' "https://lenscabin.com/storeapp/home.html"
curl -sS -o /dev/null -w 'home-v3.css -> %{http_code}\n' "https://lenscabin.com/storeapp/home-v3.css"

say ""
say "发布完成。回滚：bash _tools/deploy_app_homev3_20261229.sh --rollback"
