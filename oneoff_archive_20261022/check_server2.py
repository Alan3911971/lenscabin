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

for s in ['lenscabin-api', 'lenscabin-merchant', 'site_total']:
    run(f"systemctl cat {s} | grep -E 'ExecStart|WorkingDirectory'")

run("systemctl status lenscabin-api --no-pager -l 2>&1 | tail -12")
run("systemctl status site_total --no-pager -l 2>&1 | tail -8")
run("tail -20 /opt/lenscabin/logs/api.log 2>&1")
run("tail -10 /opt/lenscabin/logs/merchant.log 2>&1")

ssh.close()
print('DONE')
