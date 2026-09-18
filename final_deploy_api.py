# -*- coding: utf-8 -*-
"""精确清理 + 单实例启动 mod-site-api"""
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
        if out.strip(): print(out.strip()[-1200:])
        return out
    return None

# 1. 列出当前 java 进程（确认）
run("ps -ef | grep java | grep lenscabin | grep -v grep")

# 2. 精确 kill 所有 java -jar mod-site-api
run("for p in $(pgrep -f 'mod-site-api'); do kill -9 $p 2>/dev/null; done; sleep 3; echo ---; ps -ef | grep mod-site-api | grep -v grep || echo CLEAN")

# 3. 备份启动日志尾部，然后启动（单实例）
run("mv /opt/lenscabin/logs/api.log /opt/lenscabin/logs/api.log.prev 2>/dev/null; cd /opt/lenscabin && setsid nohup java -jar mod-site-api.jar --spring.profiles.active=prod --spring.config.additional-location=file:/opt/lenscabin/config/application-prod.yml >> logs/api.log 2>&1 < /dev/null & echo LAUNCHED", wait=False)
time.sleep(35)

# 4. 验证：进程数 + 健康 + 启动日志关键行
run("ps -ef | grep mod-site-api | grep -v grep || echo NO_PROCESS")
run("curl -s -o /dev/null -w 'HTTP=%{http_code}' http://localhost:8081/api/v1/device/status; echo")
run("grep -E 'Started|Tomcat started|APPLICATION FAILED|Port .* was already|BindException' /opt/lenscabin/logs/api.log | head -5")
run("tail -4 /opt/lenscabin/logs/api.log")

ssh.close()
print("DONE")
