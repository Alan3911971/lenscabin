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
        print(out.strip()[-1200:])
    if err.strip():
        print(f'[stderr] {err.strip()[-400:]}')
    print('---')

# 1. systemd services
run("systemctl list-units --type=service --all | grep -iE 'lenscabin|site' ")
# 2. java processes
run("ps aux | grep java | grep -v grep | head -10")
# 3. nginx config check
run("ls -la /www/server/nginx/sbin/nginx 2>&1 | head -2")

ssh.close()
print('DONE')
