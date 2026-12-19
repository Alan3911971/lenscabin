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

print('=== 16日 21:25-22:10 微信工具全部请求 ===')
print(run("awk '$4 >= \"[16/Sep/2026:21:25\" && $4 <= \"[16/Sep/2026:22:10\" && /wechatdevtools|MicroMessenger/' /www/wwwlogs/lenscabin.com.log | sed 's/ \\([^\"]*\\)\"/ \\1\"/' | cut -c1-200"))
ssh.close()
