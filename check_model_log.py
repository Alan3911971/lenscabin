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

print('=== 启动加载模型配置 ===')
print(run('grep -E "HuoshanTryonService configured|FaceAnalyzerService configured|加载激活的火山账号" /opt/lenscabin/logs/api.log | tail -6'))
print()
print('=== 最近 tryon/analyze 请求 ===')
print(run('grep -E "tryon|Tryon|analyze|Analyze|FaceAnalyzer" /opt/lenscabin/logs/api.log | tail -8'))
ssh.close()
