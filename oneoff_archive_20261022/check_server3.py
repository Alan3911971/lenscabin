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

run("cat /opt/lenscabin/start-services.sh 2>&1 | head -40")
run("cat /opt/lenscabin/service.sh 2>&1 | head -30")
run("ls /www/wwwroot/lenscabin.com/*.jar /www/wwwroot/lenscabin.com/*.sh 2>&1 | head -10")
run("grep -rE 'proxy_pass.*808[019]|proxy_pass.*:8080' /www/server/panel/vhost/nginx/ 2>/dev/null | head -8")

ssh.close()
print('DONE')
