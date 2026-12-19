# -*- coding: utf-8 -*-
"""部署 mod-site-api.jar：备份旧jar -> 上传新jar -> 重启 systemd 服务 -> 验证"""
import paramiko, time, sys, os

SSH_HOST = '121.229.160.2'
SSH_PORT = 5366
KEY = r'C:/Users/Administrator/.ssh/lenscabin_5366_key'
LOCAL_JAR = r'D:\workspace-java\lenscabin-platform\mod-site-api\target\mod-site-api-1.0.0-SNAPSHOT.jar'

if not os.path.exists(LOCAL_JAR):
    print('ERROR: jar not found:', LOCAL_JAR)
    sys.exit(1)

ssh = paramiko.SSHClient()
ssh.set_missing_host_key_policy(paramiko.AutoAddPolicy())
ssh.connect(SSH_HOST, port=SSH_PORT, username='root', key_filename=KEY, timeout=30)

def run(cmd, t=60):
    stdin, stdout, stderr = ssh.exec_command(cmd, timeout=t)
    try:
        out = stdout.read().decode('utf-8', 'replace')
    except Exception:
        out = ''
    return (out + stderr.read().decode('utf-8', 'replace')).strip()

print('=== 1. 备份当前 jar ===')
print(run('cp /opt/lenscabin/mod-site-api.jar /opt/lenscabin/mod-site-api.jar.bak-$(date +%Y%m%d-%H%M%S) && ls -la /opt/lenscabin/mod-site-api.jar*'))

print('=== 2. 上传新 jar ===')
sftp = ssh.open_sftp()
sftp.put(LOCAL_JAR, '/opt/lenscabin/mod-site-api.jar')
sftp.close()
print('uploaded, size:', os.path.getsize(LOCAL_JAR))

print('=== 3. 重启 api 服务 ===')
print(run('systemctl restart lenscabin-api', 30))
time.sleep(15)

print('=== 4. 验证进程 ===')
print(run('ps -ef | grep mod-site-api | grep -v grep | head -2'))

print('=== 5. 验证 records 接口 ===')
print(run('curl -s -m 15 "http://localhost:8081/api/v1/device/records?deviceSn=TC-MINIAPP&limit=5"')[:800])

print('=== 6. 验证 analyze 接口（设备可达） ===')
print(run('curl -s -m 15 "http://localhost:8081/api/v1/device/status?deviceSn=TC-MINIAPP"')[:500])

print('=== 7. 最近日志 ===')
print(run('tail -15 /opt/lenscabin/logs/api.log'))

ssh.close()
print('\n=== DONE ===')
