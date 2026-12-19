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

print('=== 微信 UA 请求（MicroMessenger）===')
print(run('grep -i "micromessenger" /www/wwwlogs/lenscabin.com.log 2>/dev/null | tail -10'))
print()
print('=== 最近所有 /api/v1/device 请求（今天 17 日）===')
print(run('grep "17/Sep" /www/wwwlogs/lenscabin.com.log | grep "api/v1/device" | tail -20'))
print()
print('=== 微信小程序域名校验文件 ===')
print(run('ls /www/wwwroot/ 2>/dev/null | head; ls /www/wwwroot/lenscabin.com/ 2>/dev/null | head'))
ssh.close()
