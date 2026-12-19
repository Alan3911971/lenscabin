#!/bin/sh
# 真实输入验证：在 :99 起 xterm，模拟按键「nihao + 空格」，
# 若 ibus 拼音生效，xterm 里应出现中文「你好」而不是字母 nihao。
set -e
DSP=:99
export DISPLAY=$DSP
[ -f /tmp/lenscabin-ime.env ] && . /tmp/lenscabin-ime.env
export GTK_IM_MODULE=ibus QT_IM_MODULE=ibus XMODIFIERS=@im=ibus DISPLAY=$DSP

ENG=$(ibus engine 2>/dev/null || echo none)
echo "engine_before=$ENG"

pkill -f "xterm -geometry 90x18+20+20" 2>/dev/null || true
rm -f /tmp/ime_test.png

xterm -geometry 90x18+20+20 -fa "Droid Sans Fallback" -fs 16 -bg white -fg black \
      -title imetest -e sh -c 'printf "INPUT> "; cat -v' >/dev/null 2>&1 &
sleep 4

WID=$(xdotool search --name "^imetest$" 2>/dev/null | head -1)
if [ -z "$WID" ]; then WID=$(xdotool search --class xterm 2>/dev/null | head -1); fi
echo "window=$WID"
[ -z "$WID" ] && { echo "NO_WINDOW"; exit 1; }

xdotool windowactivate --sync "$WID" 2>/dev/null || xdotool windowfocus "$WID" 2>/dev/null || true
sleep 1
# 逐字母发送（XIM 需要真实按键序列，不能一次 type 整串）
for k in n i h a o; do xdotool key --clearmodifiers "$k"; sleep 0.25; done
sleep 1
xdotool key --clearmodifiers space
sleep 1
xdotool key --clearmodifiers Return
sleep 1

import -window root /tmp/ime_test.png 2>/dev/null || import -display $DSP -window root /tmp/ime_test.png
ls -l /tmp/ime_test.png
echo "engine_after=$(ibus engine 2>/dev/null || echo none)"
