# -*- coding: utf-8 -*-
"""重启 lenscabin-api 并验证 records 接口"""
import paramiko, time

ssh = paramiko.SSHClient()
ssh.set_missing_host_key_policy(paramiko.AutoAddPolicy())
ssh.connect('121.229.160.2', port=5366, username='root',
            key_filename=r'C:/Users/Administrator/.ssh/lenscabin_5366_key', timeout=30)

def run(cmd, t=90):
    stdin, stdout, stderr = ssh.exec_command(cmd, timeout=t)
    try:
        out = stdout.read().decode('utf-8', 'replace')
    except Exception as e:
        out = 'READ_TIMEOUT:' + str(e)
    return (out + stderr.read().decode('utf-8', 'replace')).strip()

print('=== 当前进程 ===')
print(run('ps -ef | grep mod-site-api | grep -v grep'))

print('=== systemctl restart (nohup 方式保险) ===')
print(run('systemctl restart lenscabin-api 2>&1 || (cd /opt/lenscabin && setsid nohup java -jar mod-site-api.jar --spring.profiles.active=prod --spring.config.additional-location=file:/opt/lenscabin/config/application-prod.yml >> logs/api.log 2>&1 < /dev/null &)', 30))

print('=== 等待启动 20s ===')
time.sleep(20)

print('=== 进程确认 ===')
print(run('ps -ef | grep mod-site-api | grep -v grep'))

print('=== records 接口验证 ===')
print(run('curl -s -m 15 "http://localhost:8081/api/v1/device/records?deviceSn=TC-MINIAPP&limit=5"')[:1000])

print('=== status 接口验证 ===')
print(run('curl -s -m 15 "http://localhost:8081/api/v1/device/status?deviceSn=TC-MINIAPP"')[:500])

print('=== 日志尾部 ===')
print(run('tail -12 /opt/lenscabin/logs/api.log'))

ssh.close()
print('\n=== DONE ===')
