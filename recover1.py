# -*- coding: utf-8 -*-
import paramiko

ssh = paramiko.SSHClient()
ssh.set_missing_host_key_policy(paramiko.AutoAddPolicy())
ssh.connect('121.229.160.2', port=5366, username='root', key_filename=r'C:\Users\Administrator\.ssh\lenscabin_5366_key')

def run(cmd, timeout=40):
    stdin, stdout, stderr = ssh.exec_command(cmd, timeout=timeout)
    out = stdout.read().decode('utf-8', errors='ignore')
    err = stderr.read().decode('utf-8', errors='ignore')
    print(f'>>> {cmd[:70]}')
    if out.strip():
        print(out.strip()[-1500:])
    if err.strip():
        print(f'[stderr] {err.strip()[-300:]}')
    print('---')

# 1. start nginx
run("/etc/init.d/nginx start 2>&1 | tail -3")
run("ps aux | grep nginx | grep -v grep | head -3")
# 2. merchant failure reason
run("grep -E 'ERROR|Caused by|APPLICATION FAILED|Exception' /opt/lenscabin/logs/merchant.log | tail -8")
# 3. ports now
run("ss -tlnp 2>/dev/null | grep -E ':8080|:8081|:8089|:8090|:80 |:443 ' | head -10")

ssh.close()
print('DONE')
