# -*- coding: utf-8 -*-
"""恢复 lenscabin-site-api 的 systemd 托管（用户 2027-01-02 授权）。

既有 unit 名是 lenscabin-api.service（ExecStart 与裸进程逐字一致，WorkingDirectory=/opt/lenscabin），
12-26 停服 SIGTERM 超时被 SIGKILL 后改为裸进程并 disable，失去 Restart=always 保护。
本脚本：备份 unit + 写裸进程回退脚本 → 优雅停裸进程 → enable --now →
健康轮询 → 失败自动回退裸进程。不改 jar、不改配置、不改数据库。
"""
import subprocess
import sys

SSH = [
    "ssh", "-o", "BatchMode=yes", "-o", "ConnectTimeout=20",
    "-o", "HostKeyAlgorithms=+ssh-rsa",
    "-o", "PubkeyAcceptedAlgorithms=+ssh-rsa",
    "-o", "KexAlgorithms=+diffie-hellman-group1-sha1",
    "tycloud",
]

REMOTE = r"""set -eu
UNIT=/etc/systemd/system/lenscabin-api.service
BAK=/etc/systemd/system/lenscabin-api.service.bak-20270102_siteapi
[ -f "$UNIT" ] || { echo "FATAL: unit 不存在"; exit 1; }
[ -f "$BAK" ] || cp -p "$UNIT" "$BAK"
echo "UNIT_BACKUP=$BAK"

cat > /root/lc_site_api_bare_restore.sh <<'EOS'
#!/bin/bash
cd /opt/lenscabin
setsid nohup /usr/bin/java -Xms512m -Xmx1024m -XX:MaxMetaspaceSize=512m -jar mod-site-api.jar \
  --spring.profiles.active=prod \
  --spring.config.additional-location=file:/opt/lenscabin/config/application-prod.yml \
  >> /opt/lenscabin/logs/api-bare-fallback.log 2>&1 < /dev/null &
EOS
chmod +x /root/lc_site_api_bare_restore.sh
echo "FALLBACK_SCRIPT=/root/lc_site_api_bare_restore.sh"

PID=$(ps -eo pid,args | awk '/[j]ava.*mod-site-api\.jar/ {print $1; exit}')
echo "BARE_PID=${PID:-NONE}"
systemctl daemon-reload

if [ -n "$PID" ]; then
  kill -TERM "$PID"
  for i in $(seq 1 60); do
    kill -0 "$PID" 2>/dev/null || break
    sleep 2
  done
  if kill -0 "$PID" 2>/dev/null; then
    echo "SIGTERM_TIMEOUT=>SIGKILL"
    kill -KILL "$PID"
    for i in $(seq 1 10); do
      kill -0 "$PID" 2>/dev/null || break
      sleep 1
    done
  fi
fi

systemctl enable --now lenscabin-api
OK=0
for i in $(seq 1 60); do
  if curl -sf -o /dev/null http://127.0.0.1:8081/api/v1/store/activities; then
    OK=1
    break
  fi
  sleep 2
done

if [ "$OK" != "1" ]; then
  echo "FALLBACK_TRIGGERED"
  systemctl disable --now lenscabin-api 2>/dev/null || true
  /root/lc_site_api_bare_restore.sh
  exit 1
fi

echo "ACTIVE=$(systemctl is-active lenscabin-api)"
echo "ENABLED=$(systemctl is-enabled lenscabin-api)"
echo "NRestarts=$(systemctl show lenscabin-api -p NRestarts --value)"
echo "MainPID=$(systemctl show lenscabin-api -p MainPID --value)"
echo "HEALTH_ACTIVITIES=$(curl -s -o /dev/null -w '%{http_code}' http://127.0.0.1:8081/api/v1/store/activities)"
echo "HEALTH_DECORATION=$(curl -s -o /dev/null -w '%{http_code}' http://127.0.0.1:8081/api/v1/store/decoration)"
ss -lntp 2>/dev/null | awk '/\[::ffff:127\.0\.0\.1\]:8081/ {print substr($0,1,180)}'
"""


def main():
    payload = REMOTE.replace("\r\n", "\n").encode("utf-8")
    p = subprocess.run(SSH + ["bash -s --"], input=payload, capture_output=True)
    print(p.stdout.decode("utf-8", errors="replace"), end="")
    if p.stderr:
        print("STDERR:", p.stderr.decode("utf-8", errors="replace")[-1500:], file=sys.stderr)
    print("REMOTE_RC=", p.returncode)
    return p.returncode


if __name__ == "__main__":
    sys.exit(main())
