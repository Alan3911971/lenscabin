# -*- coding: utf-8 -*-
"""Phase2: 停systemd循环 -> 备份替换jar -> 杀旧进程 -> systemd启动 -> 验证"""
import paramiko, time

ssh = paramiko.SSHClient()
ssh.set_missing_host_key_policy(paramiko.AutoAddPolicy())
ssh.connect('121.229.160.2', port=5366, username='root', key_filename=r'C:\Users\Administrator\.ssh\lenscabin_5366_key')

def run(cmd, t=60):
    i,o,e = ssh.exec_command(cmd, timeout=t)
    return o.read().decode('utf-8','ignore'), e.read().decode('utf-8','ignore')

# 1. 停 systemd（停止 auto-restart 循环）
out, err = run("systemctl stop lenscabin-api; echo STOP_RC=$?; systemctl is-active lenscabin-api")
print('[stop]', out, err)
time.sleep(3)

# 2. 备份 + 替换 jar
out, err = run(
    "cd /opt/lenscabin && ts=$(date +%Y%m%d-%H%M%S) && "
    "cp mod-site-api.jar backup/mod-site-api.jar.bak-${ts} && "
    "cp /tmp/lenscabin-src/lenscabin-platform/mod-site-api/target/mod-site-api-1.0.0-SNAPSHOT.jar mod-site-api.jar && "
    "echo BACKUP_OK ts=${ts} && ls -la mod-site-api.jar"
)
print('[deploy]', out, err)

# 3. 杀旧进程（8081 占用者 767782）
out, _ = run("ps -ef | grep mod-site-api.jar | grep -v grep | awk '{print $2}'")
print('[old pids]', out)
for pid in out.strip().split():
    if pid:
        run("kill " + pid)
time.sleep(6)
out, _ = run("ps -ef | grep mod-site-api.jar | grep -v grep | awk '{print $2}'; echo ---; ss -tlnp | grep 8081 || echo PORT_FREE")
print('[after kill]', out)

# 4. systemd 启动（unit 自带 prod profile + config location）
out, err = run("systemctl start lenscabin-api; echo START_RC=$?", 30)
print('[start]', out, err)

# 5. 等待 + 验证
time.sleep(40)
out, err = run("systemctl is-active lenscabin-api; curl -s -o /dev/null -w 'HTTP=%{http_code}' http://127.0.0.1:8081/api/v1/store/feature-flags?storeId=1; echo; tail -5 /opt/lenscabin/logs/api.log")
print('[verify]', out, err)
ssh.close()
