# -*- coding: utf-8 -*-
import paramiko

ssh = paramiko.SSHClient()
ssh.set_missing_host_key_policy(paramiko.AutoAddPolicy())
ssh.connect('121.229.160.2', port=5366, username='root',
            key_filename=r'C:/Users/Administrator/.ssh/lenscabin_5366_key', timeout=30)

def run(cmd, t=30):
    i, o, e = ssh.exec_command(cmd, timeout=t)
    return (o.read().decode('utf-8', 'replace') + e.read().decode('utf-8', 'replace')).strip()

print('=== nginx 今天 13:20 后 device 请求 ===')
print(run("grep -E '13:(2[0-9]|3[0-9]|4[0-9])' /www/wwwlogs/lenscabin.com.log | grep -E 'device' | tail -20"))
print()
print('=== 任何时间微信 UA 请求 ===')
print(run("grep -E 'MicroMessenger|wechatdevtools' /www/wwwlogs/lenscabin.com.log | tail -10"))
print()
print('=== 当前时间(服务器) ===')
print(run("date '+%Y-%m-%d %H:%M:%S'"))
ssh.close()
