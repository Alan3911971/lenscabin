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

print('=== nginx access: /api/v1/device 最近请求 ===')
print(run('grep "api/v1/device" /www/wwwlogs/*.log 2>/dev/null | tail -15'))
print()
print('=== nginx 日志文件列表 ===')
print(run('ls -la /www/wwwlogs/ 2>/dev/null | head -10'))
ssh.close()
