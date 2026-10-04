# -*- coding: utf-8 -*-
"""拉起 mod-admin（无旧进程直接启动）+ 确认 site-api/merchant Started"""
import paramiko, io, time

HOST = "121.229.160.2"; PORT = 5366; USER = "root"
KEY = r"C:\Users\Administrator\.ssh\lenscabin_5366_key"

cli = paramiko.SSHClient()
cli.set_missing_host_key_policy(paramiko.AutoAddPolicy())
cli.connect(HOST, port=PORT, username=USER, key_filename=KEY, timeout=30)

out = {}

# 1. 确认无残留 admin 进程（用 ps 过滤，避免 pgrep 自杀）
stdin, stdout, stderr = cli.exec_command("ps -eo pid,cmd | awk '/java.*mod-admin\\.jar/ && !/awk/ {print}'", timeout=30)
out["admin_before"] = stdout.read().decode().strip() or "(无)"

# 2. nohup 启动 admin（日志写 /opt/lenscabin/logs/mod-admin.log，目录已存在）
cmd = ("cd /opt/lenscabin && nohup java -Xms256m -Xmx768m -Dserver.address=127.0.0.1 "
       "-Dspring.profiles.active=admin-prod -jar mod-admin.jar "
       "--spring.config.additional-location=file:/opt/lenscabin/config/application-admin-prod.yml "
       "> /opt/lenscabin/logs/mod-admin.log 2>&1 & echo LAUNCH_PID=$!")
stdin, stdout, stderr = cli.exec_command(cmd, timeout=30)
out["launch"] = stdout.read().decode().strip() + stderr.read().decode().strip()

time.sleep(80)
stdin, stdout, stderr = cli.exec_command("ps -eo pid,etime,cmd | grep mod-admin | grep -v grep; echo ---; tail -6 /opt/lenscabin/logs/mod-admin.log 2>&1", timeout=30)
out["admin_after"] = stdout.read().decode().strip()

# 3. site-api Started 确认
stdin, stdout, stderr = cli.exec_command("grep -E 'Started|Tomcat started' /opt/lenscabin/logs/api.log | tail -3; echo ---; curl -s -o /dev/null -w 'api_root=%{http_code}\\n' http://127.0.0.1:8081/; curl -s -o /dev/null -w 'api_login=%{http_code}\\n' -X POST http://127.0.0.1:8081/api/v1/mini/login -H 'Content-Type: application/json' -d '{}'", timeout=60)
out["site_check"] = stdout.read().decode().strip()

# 4. merchant 接口
stdin, stdout, stderr = cli.exec_command("curl -s -o /dev/null -w 'merchant_root=%{http_code}\\n' http://127.0.0.1:8090/", timeout=30)
out["merchant_check"] = stdout.read().decode().strip()

cli.close()

with io.open(r"D:\workspace-java\lenscabin-platform\_e2e\deploy_admin_relaunch.txt","w",encoding="utf-8") as f:
    for k, v in out.items():
        f.write("===== %s =====\n%s\n\n" % (k, v))
print("done")
