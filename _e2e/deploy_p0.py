# -*- coding: utf-8 -*-
"""P0 修复部署：mod-site-api -> mod-admin -> mod-merchant，逐步校验"""
import paramiko, io, os, hashlib, time, sys

HOST = "121.229.160.2"; PORT = 5366; USER = "root"
KEY = r"C:\Users\Administrator\.ssh\lenscabin_5366_key"
BASE = r"D:\workspace-java\lenscabin-platform"
LOG = os.path.join(BASE, "_e2e", "deploy_p0_result.txt")

def sha256_file(p):
    h = hashlib.sha256()
    with open(p, "rb") as f:
        for chunk in iter(lambda: f.read(1 << 20), b""):
            h.update(chunk)
    return h.hexdigest()

MODS = [
    {"name": "site-api", "local": os.path.join(BASE, "mod-site-api", "target", "mod-site-api-1.0.0-SNAPSHOT.jar"),
     "remote": "/opt/lenscabin/mod-site-api.jar", "restart": "systemctl restart lenscabin-api.service",
     "wait": 90, "check": "curl -s -o /dev/null -w '%{http_code}' http://127.0.0.1:8081/", "logtail": "tail -5 /opt/lenscabin/logs/api.log"},
    {"name": "admin", "local": os.path.join(BASE, "mod-admin", "target", "mod-admin-1.0.0-SNAPSHOT.jar"),
     "remote": "/opt/lenscabin/mod-admin.jar", "restart": None,
     "wait": 90, "check": "ss -tlnp | grep -c java", "logtail": "tail -5 /var/log/mod-admin.log 2>/dev/null || tail -5 /opt/lenscabin/logs/lenscabin-merchant/spring.log"},
    {"name": "merchant", "local": os.path.join(BASE, "mod-merchant", "target", "mod-merchant-1.0.0-SNAPSHOT.jar"),
     "remote": "/opt/lenscabin/mod-merchant.jar", "restart": "systemctl restart lenscabin-merchant.service",
     "wait": 100, "check": "curl -s -o /dev/null -w '%{http_code}' http://127.0.0.1:8090/", "logtail": "tail -5 /opt/lenscabin/logs/lenscabin-merchant/spring.log"},
]

lines = []
def log(msg):
    lines.append(msg)
    print(msg)

cli = paramiko.SSHClient()
cli.set_missing_host_key_policy(paramiko.AutoAddPolicy())
cli.connect(HOST, port=PORT, username=USER, key_filename=KEY, timeout=30)
sftp = cli.open_sftp()

try:
    for m in MODS:
        name = m["name"]
        log("===== [%s] =====" % name)
        local_sha = sha256_file(m["local"])
        log("local sha256: %s  size=%d" % (local_sha, os.path.getsize(m["local"])))

        # 上传 .new
        sftp.put(m["local"], m["remote"] + ".new")
        stdin, stdout, stderr = cli.exec_command("sha256sum %s.new" % m["remote"], timeout=60)
        remote_sha = stdout.read().decode().strip().split()[0]
        log("remote sha256: %s" % remote_sha)
        if remote_sha != local_sha:
            log("!! sha256 不一致，中止 [%s]" % name)
            break

        # 备份 + 替换
        bak = m["remote"] + ".bak-" + time.strftime("%Y%m%d-%H%M%S")
        stdin, stdout, stderr = cli.exec_command("cp -p %s %s && mv %s.new %s && ls -l %s" % (m["remote"], bak, m["remote"], m["remote"], m["remote"]), timeout=60)
        log("backup+replace: %s" % (stdout.read().decode().strip()))
        err = stderr.read().decode().strip()
        if err: log("!! stderr: %s" % err)

        # 重启
        if m["restart"]:
            stdin, stdout, stderr = cli.exec_command(m["restart"], timeout=60)
            log("restart: %s" % (stdout.read().decode().strip() or "ok"))
        else:
            # mod-admin: kill 旧进程（pgrep 精确匹配 java 特征）后 nohup 重启
            stdin, stdout, stderr = cli.exec_command("PIDS=$(pgrep -f 'java.*mod-admin\\.jar'); echo old_pids=$PIDS; [ -n \"$PIDS\" ] && kill $PIDS; sleep 3; cd /opt/lenscabin && nohup java -Xms256m -Xmx768m -Dserver.address=127.0.0.1 -Dspring.profiles.active=admin-prod -jar mod-admin.jar --spring.config.additional-location=file:/opt/lenscabin/config/application-admin-prod.yml > /var/log/mod-admin.log 2>&1 & echo started", timeout=60)
            log("admin restart: %s" % (stdout.read().decode().strip() or "ok"))

        # 等待 + 验证
        time.sleep(m["wait"])
        stdin, stdout, stderr = cli.exec_command(m["check"], timeout=30)
        check = stdout.read().decode().strip()
        log("check: %s" % (check or "(empty)"))
        stdin, stdout, stderr = cli.exec_command(m["logtail"], timeout=30)
        log("logtail:\n%s" % (stdout.read().decode().strip()[-800:] or "(empty)"))
        stdin, stdout, stderr = cli.exec_command("pgrep -f 'mod-%s\\.jar' | tail -3" % name, timeout=30)
        log("pids: %s" % stdout.read().decode().strip())
finally:
    sftp.close()
    cli.close()

with io.open(LOG, "w", encoding="utf-8") as f:
    f.write("\n".join(lines))
print("DONE ->", LOG)
