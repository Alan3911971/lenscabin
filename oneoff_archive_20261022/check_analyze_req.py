# -*- coding: utf-8 -*-
import paramiko

ssh = paramiko.SSHClient()
ssh.set_missing_host_key_policy(paramiko.AutoAddPolicy())
ssh.connect('121.229.160.2', port=5366, username='root',
            key_filename=r'C:/Users/Administrator/.ssh/lenscabin_5366_key', timeout=30)

def run(cmd, t=30):
    stdin, stdout, stderr = ssh.exec_command(cmd, timeout=t)
    try:
        out = stdout.read().decode('utf-8', 'replace')
    except Exception:
        out = ''
    return (out + stderr.read().decode('utf-8', 'replace')).strip()

print('=== api.log 今天 analyze/tryon 请求 ===')
print(run("grep -n -E 'analyze|/api/v1/device' /opt/lenscabin/logs/api.log | tail -30"))
print()
print('=== nginx lenscabin.com 最近 device 请求（今天）===')
print(run("grep -E 'device/analyze|device/tryon' /www/wwwlogs/lenscabin.com.log | tail -20"))
ssh.close()
