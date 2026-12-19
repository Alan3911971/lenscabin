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

print('=== 最近 tryon/analyze 请求（最近60行）===')
print(run('grep -E "tryon|Tryon|analyze|Analyze|TC-MINIAPP" /opt/lenscabin/logs/api.log | tail -20'))
print()
print('=== 最近 ERROR/异常 ===')
print(run('grep -E "ERROR|Exception|WARN" /opt/lenscabin/logs/api.log | tail -10'))
ssh.close()
