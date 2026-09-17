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

# 只重启 api 让新 vision_model 生效
print('RESTART:', run('systemctl restart lenscabin-api'))
time.sleep(20)
print('ACTIVE:', run('systemctl is-active lenscabin-api'))
print('MODEL LOG:', run('grep -E "FaceAnalyzerService configured via db|HuoshanTryonService configured via db" /opt/lenscabin/logs/api.log | tail -2'))
ssh.close()
