import paramiko

ssh = paramiko.SSHClient()
ssh.set_missing_host_key_policy(paramiko.AutoAddPolicy())
ssh.connect('121.229.160.2', port=5366, username='root', key_filename=r'C:\Users\Administrator\.ssh\prod_deploy_key')

# 查看应用配置文件中的数据库配置
print('查看应用配置文件中的数据库配置...')
stdin, stdout, stderr = ssh.exec_command('grep -A 10 "datasource" /opt/lenscabin/config/application-admin-prod.yml | head -20')
print(stdout.read().decode())
print(stderr.read().decode())

# 查看MySQL用户
print('查看MySQL用户...')
stdin, stdout, stderr = ssh.exec_command("mysql -uroot -p'${DB_PASSWORD:CHANGE_ME_SEE_SERVER}' -e \"SELECT user, host FROM mysql.user;\" 2>&1")
print(stdout.read().decode())
print(stderr.read().decode())

# 尝试用lenscabin用户
print('尝试用lenscabin用户...')
stdin, stdout, stderr = ssh.exec_command("mysql -ulenscabin -p'${DB_PASSWORD:CHANGE_ME_SEE_SERVER}' lenscabin -e \"SELECT 1;\" 2>&1")
print(stdout.read().decode())
print(stderr.read().decode())

ssh.close()
