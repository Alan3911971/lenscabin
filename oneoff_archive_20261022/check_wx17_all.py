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

print('=== 17日 微信工具/真机全部请求（wechatdevtools|MicroMessenger） ===')
print(run("awk '$4 >= \"[17/Sep/2026:\" && /wechatdevtools|MicroMessenger/' /www/wwwlogs/lenscabin.com.log | cut -c1-200"))
print()
print('=== 17日 全部请求前30条（看用户今天有没有测） ===')
print(run("awk '$4 >= \"[17/Sep/2026:\"' /www/wwwlogs/lenscabin.com.log | tail -30 | cut -c1-180"))
ssh.close()
