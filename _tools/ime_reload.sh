#!/bin/bash
# 重载 lenscabin-ime 为「循环守护」模式：
# 旧的 Type=simple + exec ibus-daemon 会因 daemon 自身 fork 而让 systemd 误判退出 → 无限重启。
# 新方案：主进程是永续循环，unit 稳定 active，内部 10 秒巡检把 ibus / openbox 拉回。
set +e

systemctl stop lenscabin-ime.service 2>/dev/null
pkill -f "ibus-" 2>/dev/null
sleep 2

cat > /etc/systemd/system/lenscabin-ime.service <<'UNIT'
[Unit]
Description=LensCabin noVNC 中文输入法 ibus/libpinyin on :99
After=multi-user.target

[Service]
Type=simple
Environment=DISPLAY=:99
Environment=GTK_IM_MODULE=ibus
Environment=QT_IM_MODULE=ibus
Environment=XMODIFIERS=@im=ibus
ExecStart=/usr/local/bin/lenscabin-ime-watch.sh
Restart=always
RestartSec=5
TimeoutStopSec=10
StandardOutput=append:/var/log/lenscabin-ime.log
StandardError=append:/var/log/lenscabin-ime.log

[Install]
WantedBy=multi-user.target
UNIT

cat > /usr/local/bin/lenscabin-ime-watch.sh <<'WATCH'
#!/bin/bash
# 常驻守护：保证 openbox 与 ibus-daemon 存活，引擎为 libpinyin
export DISPLAY=:99
export GTK_IM_MODULE=ibus QT_IM_MODULE=ibus XMODIFIERS=@im=ibus

cat > /tmp/lenscabin-ime.env <<ENV
export GTK_IM_MODULE=ibus
export QT_IM_MODULE=ibus
export XMODIFIERS=@im=ibus
export DISPLAY=:99
ENV
chmod 644 /tmp/lenscabin-ime.env

while true; do
    if ! pgrep -x openbox >/dev/null 2>&1; then
        openbox --sm-disable >/tmp/openbox.log 2>&1 &
        sleep 1
    fi
    if ! pgrep -f "ibus-daemon" >/dev/null 2>&1; then
        ibus-daemon -xr -d
        sleep 4
        ibus engine libpinyin >/dev/null 2>&1
    fi
    sleep 10
done
WATCH
chmod +x /usr/local/bin/lenscabin-ime-watch.sh

systemctl daemon-reload
systemctl enable lenscabin-ime.service >/dev/null 2>&1
systemctl restart lenscabin-ime.service
sleep 10

echo "=== unit ==="
printf "active="; systemctl is-active lenscabin-ime.service
printf "enabled="; systemctl is-enabled lenscabin-ime.service
printf "restarts="; systemctl show lenscabin-ime.service -p NRestarts --value
printf "mainpid="; systemctl show lenscabin-ime.service -p MainPID --value

echo "=== 进程 ==="
pgrep -a ibus-daemon | head -2 || echo NO_IBUS
pgrep -x openbox >/dev/null && echo "openbox=up" || echo "openbox=down"
printf "engine="; DISPLAY=:99 ibus engine 2>/dev/null || echo "(none)"
