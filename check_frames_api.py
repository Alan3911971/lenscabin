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

print('=== frames 500 相关日志 ===')
print(run("grep -n 'glasses/frames' /opt/lenscabin/logs/api.log | tail -5"))
print()
print('=== 最近 ERROR 栈 ===')
print(run("grep -n -A 12 'API未捕获异常' /opt/lenscabin/logs/api.log | tail -40"))
ssh.close()
