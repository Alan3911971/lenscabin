import paramiko
import time

ssh = paramiko.SSHClient()
ssh.set_missing_host_key_policy(paramiko.AutoAddPolicy())
ssh.connect('121.229.160.2', port=5366, username='root', key_filename=r'C:\Users\Administrator\.ssh\prod_deploy_key')

# 上传jar
print('上传mod-admin.jar...')
sftp = ssh.open_sftp()
sftp.put(r'D:\workspace-java\lenscabin-platform\mod-admin\target\mod-admin-1.0.0-SNAPSHOT.jar', '/opt/lenscabin/mod-admin.jar.new')
sftp.close()

# 备份旧jar，替换新jar
print('备份旧jar并替换新jar...')
cmd = 'cp /opt/lenscabin/mod-admin.jar /opt/lenscabin/mod-admin.jar.bak-$(date +%Y%m%d-%H%M%S) && mv /opt/lenscabin/mod-admin.jar.new /opt/lenscabin/mod-admin.jar'
stdin, stdout, stderr = ssh.exec_command(cmd)
print(stdout.read().decode())

# 杀掉所有mod-admin进程
print('杀掉所有mod-admin进程...')
stdin, stdout, stderr = ssh.exec_command('pkill -f mod-admin.jar')
print(stdout.read().decode())
time.sleep(5)

# 启动新进程
print('启动新进程...')
cmd = 'cd /opt/lenscabin && nohup java -jar mod-admin.jar --spring.profiles.active=prod --spring.config.additional-location=file:/opt/lenscabin/config/application-admin-prod.yml >> logs/admin.log 2>&1 < /dev/null &'
stdin, stdout, stderr = ssh.exec_command(cmd)
print(stdout.read().decode())

# 等待服务启动
print('等待服务启动...')
time.sleep(45)

# 验证服务
print('验证服务...')
stdin, stdout, stderr = ssh.exec_command('curl -s -o /dev/null -w "%{http_code}" http://localhost:8089/admin/login')
status = stdout.read().decode().strip()
print(f'服务状态码: {status}')

ssh.close()
print('部署完成！')
