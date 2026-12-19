import paramiko

ssh = paramiko.SSHClient()
ssh.set_missing_host_key_policy(paramiko.AutoAddPolicy())
ssh.connect('121.229.160.2', port=5366, username='root', key_filename=r'C:\Users\Administrator\.ssh\prod_deploy_key')

# 检查mod-admin进程
print('检查mod-admin进程...')
stdin, stdout, stderr = ssh.exec_command('ps -ef | grep mod-admin.jar | grep -v grep')
print(stdout.read().decode())

# 检查jar文件时间
print('检查jar文件时间...')
stdin, stdout, stderr = ssh.exec_command('ls -lh /opt/lenscabin/mod-admin.jar')
print(stdout.read().decode())

# 查看最近的日志
print('查看最近的日志...')
stdin, stdout, stderr = ssh.exec_command('tail -50 /opt/lenscabin/logs/admin.log')
print(stdout.read().decode())

ssh.close()
