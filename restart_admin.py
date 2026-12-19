import paramiko
import time

ssh = paramiko.SSHClient()
ssh.set_missing_host_key_policy(paramiko.AutoAddPolicy())
ssh.connect('121.229.160.2', port=5366, username='root', key_filename=r'C:\Users\Administrator\.ssh\prod_deploy_key')

# 杀掉所有mod-admin进程
print('杀掉所有mod-admin进程...')
stdin, stdout, stderr = ssh.exec_command('pkill -f mod-admin.jar')
print(stdout.read().decode())
print(stderr.read().decode())
time.sleep(5)

# 确认进程已经被杀掉
print('确认进程已经被杀掉...')
stdin, stdout, stderr = ssh.exec_command('ps -ef | grep mod-admin.jar | grep -v grep')
result = stdout.read().decode().strip()
print(f'剩余进程: {result}')

# 确认端口已经释放
print('确认端口已经释放...')
stdin, stdout, stderr = ssh.exec_command('netstat -tlnp | grep 8089')
result = stdout.read().decode().strip()
print(f'端口8089状态: {result}')

# 启动新进程
print('启动新进程...')
cmd = 'cd /opt/lenscabin && nohup java -jar mod-admin.jar --spring.profiles.active=prod --spring.config.additional-location=file:/opt/lenscabin/config/application-admin-prod.yml >> logs/admin.log 2>&1 < /dev/null &'
stdin, stdout, stderr = ssh.exec_command(cmd)
print(stdout.read().decode())
print(stderr.read().decode())

# 等待服务启动
print('等待服务启动...')
time.sleep(45)

# 验证服务
print('验证服务...')
stdin, stdout, stderr = ssh.exec_command('curl -s -o /dev/null -w "%{http_code}" http://localhost:8089/admin/login')
status = stdout.read().decode().strip()
print(f'服务状态码: {status}')

# 查看进程
print('查看进程...')
stdin, stdout, stderr = ssh.exec_command('ps -ef | grep mod-admin.jar | grep -v grep')
print(stdout.read().decode())

ssh.close()
print('部署完成！')
