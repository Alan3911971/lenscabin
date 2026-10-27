#!/bin/sh
# 硬验证：xterm 里跑 cat > 文件，用 xdotool 逐键发 n i h a o + 空格，
# 看落到文件里的到底是中文「你好」还是字母 "nihao"。不依赖截图判读。
DSP=:99
export DISPLAY=$DSP
[ -f /tmp/lenscabin-ime.env ] && . /tmp/lenscabin-ime.env
export GTK_IM_MODULE=ibus QT_IM_MODULE=ibus XMODIFIERS=@im=ibus DISPLAY=$DSP

rm -f /tmp/ime_input.txt
echo "engine=$(ibus engine 2>/dev/null || echo none)"

xterm -geometry 90x18+20+20 -title imetest2 -e sh -c 'cat > /tmp/ime_input.txt' >/dev/null 2>&1 &
sleep 4

WID=$(xdotool search --name "imetest2" | head -1)
echo "window=$WID"
[ -z "$WID" ] && { echo "NO_WINDOW"; exit 1; }

xdotool windowactivate --sync "$WID" 2>/dev/null || true
sleep 1
for k in n i h a o; do xdotool key --clearmodifiers "$k"; sleep 0.3; done
sleep 1
xdotool key --clearmodifiers space
sleep 1
xdotool key --clearmodifiers Return
sleep 2

pkill -f "cat > /tmp/ime_input.txt" 2>/dev/null || true
pkill -f "xterm -geometry 90x18+20+20 -title imetest2" 2>/dev/null || true
echo "--- 文件内容 ---"
if [ -f /tmp/ime_input.txt ]; then
  od -c /tmp/ime_input.txt | head -4
  echo "文本: $(cat /tmp/ime_input.txt)"
else
  echo "NO_FILE"
fi
