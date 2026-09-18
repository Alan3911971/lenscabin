# -*- coding: utf-8 -*-
import paramiko
ssh = paramiko.SSHClient()
ssh.set_missing_host_key_policy(paramiko.AutoAddPolicy())
ssh.connect('121.229.160.2', port=5366, username='root', key_filename=r'C:\Users\Administrator\.ssh\lenscabin_5366_key', timeout=30)
def run(cmd, t=30):
    i,o,e = ssh.exec_command(cmd, timeout=t)
    try: out = o.read().decode('utf-8','replace')
    except Exception: out='(timeout)'
    print('>>>',cmd); print(out.strip()[-1200:]); print()

# 1. C端首页
run("curl -s -o /dev/null -w 'FRONT HTTP=%{http_code}' http://localhost:8080/; echo")
# 2. API 健康
run("curl -s -o /dev/null -w 'API HTTP=%{http_code}' http://localhost:8081/api/v1/device/status; echo")
# 3. api 日志最近错误
run("tail -40 /opt/lenscabin/logs/api.log | grep -E 'ERROR|Exception|Caused by' | tail -15")
# 4. frontend 日志最近错误
run("tail -40 /opt/lenscabin/logs/frontend.log | grep -E 'ERROR|Exception|Caused by' | tail -15")
# 5. 各服务进程
run("ps -ef | grep 'mod-site' | grep -v grep")
ssh.close()
print("OK")
