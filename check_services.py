# -*- coding: utf-8 -*-
import paramiko, time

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
    try:
        err = stderr.read().decode()
    except Exception:
        err = ''
    return (out + err).strip()

print('ADMIN PROC:', run('pgrep -af "mod-admin.jar" | head -3'))
print('API PROC:', run('systemctl is-active lenscabin-api'))
print('API HEALTH:', run('curl -s -o /dev/null -w "%{http_code}" --max-time 10 http://localhost:8081/api/v1/device/status'))
print('ADMIN HEALTH:', run('curl -s -o /dev/null -w "%{http_code}" --max-time 10 http://localhost:8089/admin/login'))
ssh.close()
