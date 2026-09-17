# -*- coding: utf-8 -*-
import paramiko

ssh = paramiko.SSHClient()
ssh.set_missing_host_key_policy(paramiko.AutoAddPolicy())
ssh.connect('121.229.160.2', port=5366, username='root',
            key_filename=r'C:/Users/Administrator/.ssh/lenscabin_5366_key', timeout=30)

def run(cmd, t=30):
    stdin, stdout, stderr = ssh.exec_command(cmd, timeout=t)
    try:
        out = stdout.read().decode()
    except Exception:
        out = ''
    return (out + stderr.read().decode()).strip()

print('=== GET /api/v1/device/records (TC-MINIAPP) ===')
print(run('curl -s -m 10 "http://localhost:8081/api/v1/device/records?deviceSn=TC-MINIAPP&limit=5"')[:1000])
print()
print('=== GET /api/v1/device/status ===')
print(run('curl -s -m 10 "http://localhost:8081/api/v1/device/status"')[:500])
ssh.close()
