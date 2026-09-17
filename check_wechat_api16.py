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

print('=== 16日 微信工具全部请求（含api）===')
print(run('grep -E "16/Sep.*(wechatdevtools|MicroMessenger)" /www/wwwlogs/lenscabin.com.log 2>/dev/null | grep -v "/uploads/" | tail -20'))
print()
print('=== 16日 api/v1/device 全部请求 ===')
print(run('grep "16/Sep" /www/wwwlogs/lenscabin.com.log | grep "api/v1/device" | tail -20'))
ssh.close()
