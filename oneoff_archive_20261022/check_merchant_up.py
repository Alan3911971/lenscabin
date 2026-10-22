#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""检查/拉起 mod-merchant 8090"""
import paramiko, time

HOST, PORT, USER, KEY = "121.229.160.2", 5366, "root", r"C:\Users\Administrator\.ssh\lenscabin_5366_key"

def run(cli, cmd, timeout=60, read=True):
    stdin, stdout, stderr = cli.exec_command(cmd, timeout=timeout)
    out = err = ""
    if read:
        out = stdout.read().decode("utf-8", "ignore").strip()
        err = stderr.read().decode("utf-8", "ignore").strip()
    return out, err

cli = paramiko.SSHClient()
cli.set_missing_host_key_policy(paramiko.AutoAddPolicy())
cli.connect(HOST, port=PORT, username=USER, key_filename=KEY, timeout=30)

out, err = run(cli, "ps -ef | grep mod-merchant | grep -v grep | awk '{print $2}'")
print("current pids:", out, err)
if not out.strip():
    print("starting mod-merchant...")
    # 不读 stdout，避免 pipe 阻塞
    ch = cli.get_transport().open_session()
    ch.exec_command("cd /opt/lenscabin && setsid nohup java -jar mod-merchant.jar --spring.profiles.active=prod --spring.config.additional-location=file:/opt/lenscabin/config/application-factory-prod.yml >> logs/merchant.log 2>&1 < /dev/null >/dev/null 2>&1 & echo __STARTED__")
    time.sleep(2)

for i in range(12):
    time.sleep(5)
    out, err = run(cli, "curl -s -o /dev/null -w '%{http_code}' http://localhost:8090/merchant/products")
    if out.strip() in ("200", "302"):
        print("merchant UP:", out)
        break
    print("waiting...", out)
else:
    print("NOT UP yet")
out, err = run(cli, "tail -15 /opt/lenscabin/logs/merchant.log")
print(out, err)
out, err = run(cli, "curl -s -o /dev/null -w '%{http_code}' http://localhost:8090/merchant/media/upload")
print("media/upload http:", out)
cli.close()
print("DONE")
