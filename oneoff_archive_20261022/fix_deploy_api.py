# -*- coding: utf-8 -*-
"""检查/修复 mod-site-api 进程并验证"""
import paramiko, time

HOST = "121.229.160.2"; PORT = 5366
KEY = r"C:\Users\Administrator\.ssh\lenscabin_5366_key"

ssh = paramiko.SSHClient()
ssh.set_missing_host_key_policy(paramiko.AutoAddPolicy())
ssh.connect(HOST, port=PORT, username="root", key_filename=KEY, timeout=30)

def run(cmd, timeout=30):
    print(">>>", cmd)
    stdin, stdout, stderr = ssh.exec_command(cmd, timeout=timeout)
    out = stdout.read().decode("utf-8", "replace")
    err = stderr.read().decode("utf-8", "replace")
    if out.strip(): print(out.strip()[-1200:])
    if err.strip(): print("ERR:", err.strip()[-600:])
    return out

# 1. 检查当前进程
run("ps -ef | grep mod-site-api | grep -v grep || echo NO_PROCESS")

# 2. 若存在旧进程则杀掉
run("pkill -9 -f 'mod-site-api.jar' || true")
time.sleep(2)
run("ps -ef | grep mod-site-api | grep -v grep || echo NO_PROCESS_AFTER_KILL")

# 3. 检查 jar 版本（md5 应匹配本地新包）
run("ls -la /opt/lenscabin/mod-site-api.jar /opt/lenscabin/mod-site-api.jar.bak-20260917")

# 4. 用 nohup 启动（分离式，不等待）
run("cd /opt/lenscabin && nohup java -jar mod-site-api.jar "
    "--spring.profiles.active=prod "
    "--spring.config.additional-location=file:/opt/lenscabin/config/application-prod.yml "
    ">> logs/api.log 2>&1 < /dev/null & echo STARTED_PID=$!", timeout=15)
time.sleep(20)

# 5. 验证
run("ps -ef | grep mod-site-api | grep -v grep || echo NO_PROCESS")
out = run("curl -s -o /dev/null -w '%{http_code}' http://localhost:8081/api/v1/device/status || echo CURL_FAIL")
print("HEALTH_CODE:", out.strip())
run("tail -8 /opt/lenscabin/logs/api.log")

ssh.close()
print("DONE")
