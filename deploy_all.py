import paramiko
import sys

ssh = paramiko.SSHClient()
ssh.set_missing_host_key_policy(paramiko.AutoAddPolicy())
ssh.connect('121.229.160.2', port=5366, username='root', key_filename=r'C:\Users\Administrator\.ssh\lenscabin_5366_key')

sftp = ssh.open_sftp()

# 1. 上传 mod-site-api.jar
print('=== Uploading mod-site-api.jar ===')
sftp.put(r'D:\workspace-java\lenscabin-platform\mod-site-api\target\mod-site-api-1.0.0-SNAPSHOT.jar',
         '/opt/lenscabin/mod-site-api.jar.new')
print('site-api uploaded')

# 2. 上传 mod-admin.jar
print('=== Uploading mod-admin.jar ===')
sftp.put(r'D:\workspace-java\lenscabin-platform\mod-admin\target\mod-admin-1.0.0-SNAPSHOT.jar',
         '/opt/lenscabin/mod-admin.jar.new')
print('admin uploaded')
sftp.close()

def run(cmd, timeout=60):
    print(f'>>> {cmd}')
    stdin, stdout, stderr = ssh.exec_command(cmd, timeout=timeout)
    out = stdout.read().decode('utf-8', errors='ignore')
    err = stderr.read().decode('utf-8', errors='ignore')
    if out.strip():
        print(out[-2000:])
    if err.strip():
        print(f'[stderr] {err[-1000:]}')
    return out

# 3. 备份 + 替换 site-api
run('cp /opt/lenscabin/mod-site-api.jar /opt/lenscabin/mod-site-api.jar.bak-$(date +%Y%m%d-%H%M%S)')
run('mv /opt/lenscabin/mod-site-api.jar.new /opt/lenscabin/mod-site-api.jar')

# 4. 备份 + 替换 admin
run('cp /opt/lenscabin/mod-admin.jar /opt/lenscabin/mod-admin.jar.bak-$(date +%Y%m%d-%H%M%S)')
run('mv /opt/lenscabin/mod-admin.jar.new /opt/lenscabin/mod-admin.jar')

# 5. 强杀旧进程（避免 pkill 自杀：用正则技巧）
run("pkill -9 -f '[m]od-site-api.jar'; pkill -9 -f '[m]od-admin.jar'; sleep 3")
run('ps -ef | grep -E "[m]od-(site-api|admin)" | grep -v grep; echo PROCESS_CHECK_DONE')

# 6. 启动 site-api
run('cd /opt/lenscabin && setsid nohup java -jar mod-site-api.jar --spring.profiles.active=prod --spring.config.additional-location=file:/opt/lenscabin/config/application-prod.yml >> logs/api.log 2>&1 < /dev/null & echo SITE_API_STARTED')

# 7. 启动 admin
run('cd /opt/lenscabin && setsid nohup java -jar mod-admin.jar --spring.profiles.active=prod --spring.config.additional-location=file:/opt/lenscabin/config/application-admin-prod.yml >> logs/admin.log 2>&1 < /dev/null & echo ADMIN_STARTED')

import time
time.sleep(25)

# 8. 验证
run('ps -ef | grep -E "[m]od-(site-api|admin)" | grep -v grep; echo ---')
run('curl -s -m 5 -o /dev/null -w "site-api:%{http_code}\\n" "http://localhost:8081/api/v1/device/status?deviceSn=TEST_VERIFY"')
run('curl -s -m 5 -o /dev/null -w "admin:%{http_code}\\n" "http://localhost:8089/admin/')

ssh.close()
print('DEPLOY_ALL_DONE')
