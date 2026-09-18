# -*- coding: utf-8 -*-
import paramiko
ssh = paramiko.SSHClient()
ssh.set_missing_host_key_policy(paramiko.AutoAddPolicy())
ssh.connect('121.229.160.2', port=5366, username='root', key_filename=r'C:\Users\Administrator\.ssh\lenscabin_5366_key', timeout=30)
def run(cmd, t=30):
    i,o,e = ssh.exec_command(cmd, timeout=t)
    try: out = o.read().decode('utf-8','replace')
    except Exception: out='(timeout)'
    print('>>>',cmd); print(out.strip()[-1800:]); print()

# 触发 banners 接口后看日志
run('curl -s -o /dev/null -w "BANNERS HTTP=%{http_code}" http://localhost:8081/api/v1/banners; echo')
run("grep -n 'banners' /opt/lenscabin/logs/api.log | tail -5")
run("grep -A25 'ApiExceptionHandler' /opt/lenscabin/logs/api.log | tail -30")
ssh.close()
print("OK")
