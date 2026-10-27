#!/bin/sh
# 硬验证 v3：诊断到位。确认窗口真实存在 → 确认焦点 → 发拼音 → 读文件。
# 教训：不能用 pkill 收尾（SIGHUP 会杀掉未 flush 的 cat，文件就是 0 字节）。
DSP=:99
export DISPLAY=$DSP
[ -f /tmp/lenscabin-ime.env ] && . /tmp/lenscabin-ime.env
export GTK_IM_MODULE=ibus QT_IM_MODULE=ibus XMODIFIERS=@im=ibus DISPLAY=$DSP

rm -f /tmp/ime_input.txt /tmp/xterm_err.log
echo "engine=$(ibus engine 2>/dev/null || echo none)"
echo "wm=$(pgrep -f 'openbox' | head -1)"

# 用脚本文件承载 cat，避免 -e 参数里的重定向被误解
cat > /tmp/ime_sink.sh <<'SINK'
#!/bin/sh
cat > /tmp/ime_input.txt
SINK
chmod +x /tmp/ime_sink.sh

xterm -geometry 90x18+20+20 -title imetest3 -e /tmp/ime_sink.sh >/tmp/xterm_err.log 2>&1 &
XPID=$!
sleep 4

echo "xterm_pid=$XPID alive=$(kill -0 $XPID 2>/dev/null && echo yes || echo no)"
[ -s /tmp/xterm_err.log ] && { echo "xterm_err:"; cat /tmp/xterm_err.log | head -5; }

WID=$(xdotool search --name "^imetest3$" 2>/dev/null | tail -1)
echo "window=$WID name=$(xdotool getwindowname $WID 2>/dev/null) wpid=$(xdotool getwindowpid $WID 2>/dev/null)"
[ -z "$WID" ] && { echo "NO_WINDOW"; exit 1; }

# 无 WM 时用 XSetInputFocus 直接夺焦点，再用 XTEST 发真实按键
# （--window 走 XSendEvent，xterm 会忽略合成事件，所以必须不带 --window）
xdotool windowfocus "$WID" 2>&1 | head -2 || true
sleep 1
echo "focus_now=$(xdotool getwindowfocus 2>/dev/null)"

xdotool type --clearmodifiers --delay 350 "nihao" 2>&1 | head -2
sleep 1
xdotool key --clearmodifiers space 2>&1 | head -2
sleep 1
xdotool key --clearmodifiers Return 2>&1 | head -2
sleep 2

echo "--- 文件内容 ---"
if [ -f /tmp/ime_input.txt ]; then
  echo "bytes=$(stat -c %s /tmp/ime_input.txt)"
  od -c /tmp/ime_input.txt | head -4
  echo "文本: $(cat /tmp/ime_input.txt)"
else
  echo "NO_FILE"
fi
