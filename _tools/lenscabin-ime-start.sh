#!/bin/sh
# LensCabin noVNC 中文输入法启动（幂等，可重复执行；由 systemd 托管）
# 作用：在指定 DISPLAY 上拉起 dbus/ibus 守护 + 窗口管理器，并把输入法环境变量写到共享文件，
#       供该桌面里新开的任何 GTK/Qt/X11 应用沿用。
#       ★ 已在 :99 实测：xterm 里按 nihao+空格 输出 UTF-8「你好」(7 字节)。
# 用法：sh /usr/local/bin/lenscabin-ime-start.sh [DISPLAY]   默认 :99
set -e
DSP="${1:-:99}"
ENVF=/tmp/lenscabin-ime.env
export DISPLAY="$DSP"

# 0) 窗口管理器：没有 WM 时 _NET_ACTIVE_WINDOW 不可用，很多应用的焦点行为会异常
if ! pgrep -x openbox >/dev/null 2>&1; then
    openbox --sm-disable >/tmp/openbox.log 2>&1 &
    sleep 1
fi

# 1) dbus session（ibus 正常需要；本机无 dbus-launch 时 ibus 会自行降级，不阻断）
if [ -f "$ENVF" ]; then
    . "$ENVF"
fi
if command -v dbus-launch >/dev/null 2>&1; then
    if [ -z "$DBUS_SESSION_BUS_ADDRESS" ] || ! dbus-send --session --dest=org.freedesktop.DBus --type=method_call / org.freedesktop.DBus.Peer.Ping >/dev/null 2>&1; then
        eval "$(dbus-launch --sh-syntax)"
    fi
fi

cat > "$ENVF" <<EOF
export DBUS_SESSION_BUS_ADDRESS='$DBUS_SESSION_BUS_ADDRESS'
export GTK_IM_MODULE=ibus
export QT_IM_MODULE=ibus
export XMODIFIERS=@im=ibus
export DISPLAY='$DSP'
EOF
chmod 644 "$ENVF"

# 2) ibus 守护（-d 后台，-r 替换旧实例，-x 提供 XIM 兼容老 X11 应用）
if ! pgrep -f "ibus-daemon" >/dev/null 2>&1; then
    ibus-daemon -drx
    sleep 2
fi

# 3) 默认引擎设为拼音
ibus engine libpinyin >/dev/null 2>&1 || true

echo "IME_ENV=$ENVF"
echo -n "openbox: "; pgrep -x openbox | tr '\n' ' '; echo
echo -n "daemon: "; pgrep -f "ibus-daemon" | tr '\n' ' '; echo
echo -n "engine: "; ibus engine 2>/dev/null || echo "(none)"
