# -*- coding: utf-8 -*-
"""清理重复进程，单实例启动并验证"""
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
        try:
            out = stdout.read().decode("utf-8", "replace")
        except Exception:
            out = "(read timeout)"
        if out.strip(): print(out.strip()[-1000:])
        return out
    return None

# 1. 杀掉所有 mod-site-api 进程（含 bash wrapper）
run("pkill -9 -f 'mod-site-api.jar'; pkill -9 -f 'bash -c cd /opt/lenscabin'; sleep 3; ps -ef | grep mod-site-api | grep -v grep || echo CLEAN")

# 2. 单实例启动（detach，不等待）
run("cd /opt/lenscabin && setsid nohup java -jar mod-site-api.jar --spring.profiles.active=prod --spring.config.additional-location=file:/opt/lenscabin/config/application-prod.yml >> logs/api.log 2>&1 < /dev/null & echo LAUNCHED", wait=False)
time.sleep(30)

# 3. 验证
run("ps -ef | grep mod-site-api | grep -v grep || echo NO_PROCESS")
run("curl -s -o /dev/null -w 'HTTP=%{http_code}' http://localhost:8081/api/v1/device/status; echo")
run("tail -5 /opt/lenscabin/logs/api.log")

ssh.close()
print("DONE")
