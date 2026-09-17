# -*- coding: utf-8 -*-
import paramiko, time

ssh = paramiko.SSHClient()
ssh.set_missing_host_key_policy(paramiko.AutoAddPolicy())
ssh.connect('121.229.160.2', port=5366, username='root',
            key_filename=r'C:/Users/Administrator/.ssh/lenscabin_5366_key', timeout=30)

def run(cmd, t=120):
    stdin, stdout, stderr = ssh.exec_command(cmd, timeout=t)
    return (stdout.read().decode() + stderr.read().decode()).strip()

pids = run('pgrep -f "mod-admin.jar"')
print('OLD PIDS:', pids)
for pid in pids.split():
    run('kill %s' % pid)
time.sleep(3)
run('cd /opt/lenscabin && setsid nohup java -jar mod-admin.jar '
    '--spring.profiles.active=prod '
    '--spring.config.additional-location=file:/opt/lenscabin/config/application-admin-prod.yml '
    '>> logs/admin.log 2>&1 < /dev/null & echo STARTED')
time.sleep(12)
print('NEW PID:', run('pgrep -f "mod-admin.jar"'))
print('HEALTH:', run('curl -s -o /dev/null -w "%{http_code}" http://localhost:8089/admin/login'))
print('API HEALTH:', run('curl -s -o /dev/null -w "%{http_code}" http://localhost:8081/api/v1/device/status'))
ssh.close()
