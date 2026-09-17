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
    try:
        err = stderr.read().decode()
    except Exception:
        err = ''
    return (out + err).strip()

print('=== API 最近日志（模型/错误相关）===')
print(run('tail -60 /opt/lenscabin/logs/api.log | grep -E "model|Model|FaceAnalyzer|Ark|ark|ERROR|Exception|configured" | tail -25'))
print()
print('=== API 启动状态 ===')
print(run('systemctl status lenscabin-api --no-pager -l 2>&1 | head -8'))
ssh.close()
