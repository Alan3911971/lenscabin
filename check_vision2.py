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

print('=== 最近 FaceAnalyzer 日志（确认无 404）===')
print(run('grep -E "FaceAnalyzer" /opt/lenscabin/logs/api.log | tail -4'))
print()
print('=== 最近 Ark vision 错误 ===')
print(run('grep -E "vision API returned|not available" /opt/lenscabin/logs/api.log | tail -3'))
ssh.close()
