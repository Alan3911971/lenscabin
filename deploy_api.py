import paramiko
import os

# SSH连接配置
ssh = paramiko.SSHClient()
ssh.set_missing_host_key_policy(paramiko.AutoAddPolicy())
ssh.connect('121.229.160.2', port=5366, username='root', key_filename=r'C:\Users\Administrator\.ssh\lenscabin_5366_key')

# 上传jar文件
sftp = ssh.open_sftp()
local_path = r'D:\workspace-java\lenscabin-platform\mod-site-api\target\mod-site-api-1.0.0-SNAPSHOT.jar'
remote_path = '/opt/lenscabin/mod-site-api.jar.new'
print('Uploading jar file...')
sftp.put(local_path, remote_path)
sftp.close()
print('Upload complete')

# 备份当前jar，停止旧进程，启动新进程
commands = [
    'cp /opt/lenscabin/mod-site-api.jar /opt/lenscabin/mod-site-api.jar.bak-$(date +%Y%m%d-%H%M%S)',
    'mv /opt/lenscabin/mod-site-api.jar.new /opt/lenscabin/mod-site-api.jar',
    'ps -ef | grep mod-site-api | grep -v grep | awk "{print \\$2}" | xargs -r kill',
    'sleep 3',
    'cd /opt/lenscabin && setsid nohup java -jar mod-site-api.jar --spring.profiles.active=prod --spring.config.additional-location=file:/opt/lenscabin/config/application-prod.yml >> logs/api.log 2>&1 < /dev/null &',
    'sleep 8',
    'ps -ef | grep mod-site-api | grep -v grep',
    'tail -30 /opt/lenscabin/logs/api.log'
]

for cmd in commands:
    print(f'Executing: {cmd}')
    stdin, stdout, stderr = ssh.exec_command(cmd)
    print(stdout.read().decode('utf-8', errors='ignore'))
    error = stderr.read().decode('utf-8', errors='ignore')
    if error:
        print(f'Error: {error}')

ssh.close()
print('Deployment complete')
