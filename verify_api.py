# -*- coding: utf-8 -*-
"""确认 mod-site-api 进程并验证（不阻塞读后台命令）"""
import paramiko, time

HOST = "121.229.160.2"; PORT = 5366
KEY = r"C:\Users\Administrator\.ssh\lenscabin_5366_key"

ssh = paramiko.SSHClient()
ssh.set_missing_host_key_policy(paramiko.AutoAddPolicy())
ssh.connect(HOST, port=PORT, username="root", key_filename=KEY, timeout=30)

def run(cmd, timeout=30, wait=True):
    print(">>>", cmd)
    stdin, stdout, stderr = ssh.exec_command(cmd, timeout=timeout)
    if wait:
        out = stdout.read().decode("utf-8", "replace")
        err = stderr.read().decode("utf-8", "replace")
        if out.strip(): print(out.strip()[-1200:])
        if err.strip(): print("ERR:", err.strip()[-400:])
        return out
    return None

# 1. 当前进程
run("ps -ef | grep mod-site-api | grep -v grep || echo NO_PROCESS")

# 2. 若没有进程，用 set -m 后台方式启动（不等待）
run("pgrep -f 'mod-site-api.jar' >/dev/null || (cd /opt/lenscabin && setsid nohup java -jar mod-site-api.jar --spring.profiles.active=prod --spring.config.additional-location=file:/opt/lenscabin/config/application-prod.yml >> logs/api.log 2>&1 < /dev/null & echo LAUNCHED)", wait=False)
time.sleep(25)

# 3. 验证进程 + 健康检查
run("ps -ef | grep mod-site-api | grep -v grep || echo NO_PROCESS")
run("curl -s -o /dev/null -w 'HTTP=%{http_code}' http://localhost:8081/api/v1/device/status; echo")
run("tail -6 /opt/lenscabin/logs/api.log")

ssh.close()
print("DONE")
