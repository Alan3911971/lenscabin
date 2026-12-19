# -*- coding: utf-8 -*-
"""部署 mod-site-api 到生产(121.229.160.2:5366)"""
import paramiko, os, time

HOST = "121.229.160.2"
PORT = 5366
KEY = r"C:\Users\Administrator\.ssh\lenscabin_5366_key"
JAR = r"D:\workspace-java\lenscabin-platform\mod-site-api\target\mod-site-api-1.0.0-SNAPSHOT.jar"
BAK = "/opt/lenscabin/mod-site-api.jar.bak-20260917"

ssh = paramiko.SSHClient()
ssh.set_missing_host_key_policy(paramiko.AutoAddPolicy())
ssh.connect(HOST, port=PORT, username="root", key_filename=KEY, timeout=30)

def run(cmd, timeout=60):
    print(">>>", cmd)
    stdin, stdout, stderr = ssh.exec_command(cmd, timeout=timeout)
    out = stdout.read().decode("utf-8", "replace")
    err = stderr.read().decode("utf-8", "replace")
    if out.strip(): print(out.strip()[-1500:])
    if err.strip(): print("ERR:", err.strip()[-800:])
    return out, err

# 1. 备份当前 jar
run(f"ls -la {BAK} 2>/dev/null || cp /opt/lenscabin/mod-site-api.jar {BAK} && ls -la /opt/lenscabin/mod-site-api.jar")

# 2. 上传新 jar
sftp = ssh.open_sftp()
sftp.put(JAR, "/opt/lenscabin/mod-site-api.jar.new")
sftp.close()
print("UPLOADED new jar")

# 3. 停旧进程
run("pkill -f 'mod-site-api.jar' || true")
time.sleep(2)
run("ps -ef | grep mod-site-api | grep -v grep || echo 'no api process'")

# 4. 替换 jar
run("mv /opt/lenscabin/mod-site-api.jar.new /opt/lenscabin/mod-site-api.jar && ls -la /opt/lenscabin/mod-site-api.jar")

# 5. 启动
run("cd /opt/lenscabin && setsid nohup java -jar mod-site-api.jar "
    "--spring.profiles.active=prod "
    "--spring.config.additional-location=file:/opt/lenscabin/config/application-prod.yml "
    ">> logs/api.log 2>&1 < /dev/null & disown")
time.sleep(15)

# 6. 验证
out, err = run("curl -s -o /dev/null -w '%{http_code}' http://localhost:8081/api/v1/device/status || echo 'curl failed'")
print("HEALTH:", out.strip())
run("tail -5 /opt/lenscabin/logs/api.log")

ssh.close()
print("DONE")
