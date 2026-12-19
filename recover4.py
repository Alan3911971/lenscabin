# -*- coding: utf-8 -*-
import paramiko, time

ssh = paramiko.SSHClient()
ssh.set_missing_host_key_policy(paramiko.AutoAddPolicy())
ssh.connect('121.229.160.2', port=5366, username='root', key_filename=r'C:\Users\Administrator\.ssh\lenscabin_5366_key')

def run(cmd, timeout=60):
    stdin, stdout, stderr = ssh.exec_command(cmd, timeout=timeout)
    out = stdout.read().decode('utf-8', errors='ignore')
    err = stderr.read().decode('utf-8', errors='ignore')
    print(f'>>> {cmd[:70]}')
    if out.strip():
        print(out.strip()[-1200:])
    if err.strip():
        print(f'[stderr] {err.strip()[-300:]}')
    print('---')

# start admin (8089) - new jar already in /opt/lenscabin
run("cd /opt/lenscabin && nohup java -jar mod-admin.jar --spring.profiles.active=prod --spring.config.additional-location=file:/opt/lenscabin/config/application-admin-prod.yml >> logs/admin.log 2>&1 < /dev/null & echo ADMIN_PID=$!")
# start frontend (8080) - jar in web dir
run("cd /www/wwwroot/lenscabin.com && nohup java -jar mod-site-frontend.jar --spring.profiles.active=prod --spring.config.additional-location=file:/opt/lenscabin/config/application-prod.yml >> /opt/lenscabin/logs/frontend.log 2>&1 < /dev/null & echo FRONTEND_PID=$!")

print('waiting 40s for startup...')
time.sleep(40)

run("ss -tlnp 2>/dev/null | grep -E ':8080|:8081|:8089|:8090' | head -8")
run("tail -3 /opt/lenscabin/logs/admin.log")
run("tail -3 /opt/lenscabin/logs/frontend.log")

ssh.close()
print('DONE')
