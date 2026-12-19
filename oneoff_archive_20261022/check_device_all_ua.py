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

print('=== 16日 21:30-22:10 所有 device API 请求（不限UA） ===')
print(run("awk '$4 >= \"[16/Sep/2026:21:30\" && $4 <= \"[16/Sep/2026:22:10\" && /device/' /www/wwwlogs/lenscabin.com.log | cut -c1-220"))
print()
print('=== 16日 23:00-23:59 所有 device 请求（另一AI调试时间） ===')
print(run("awk '$4 >= \"[16/Sep/2026:23:00\" && $4 <= \"[16/Sep/2026:23:59\" && /device/' /www/wwwlogs/lenscabin.com.log | cut -c1-220"))
print()
print('=== 17日 全天 device 请求（不限UA） ===')
print(run("awk '$4 >= \"[17/Sep/2026:\" && /device/' /www/wwwlogs/lenscabin.com.log | cut -c1-220"))
ssh.close()
