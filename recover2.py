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
        print(f'[stderr] {err.strip()[-300:]}')
    print('---')

# which yml uses which port
run("grep -E 'port:' /opt/lenscabin/config/application-prod.yml /opt/lenscabin/config/application-admin-prod.yml /opt/lenscabin/config/application-factory-prod.yml 2>&1")
# frontend jar size
run("ls -la /www/wwwroot/lenscabin.com/mod-site-frontend.jar")
# check how frontend was started (history)
run("grep -E 'mod-site-frontend' /root/.bash_history 2>/dev/null | tail -5")
run("cat /www/wwwroot/lenscabin.com/deploy-prod-merchant.sh 2>/dev/null | head -20")

ssh.close()
print('DONE')
