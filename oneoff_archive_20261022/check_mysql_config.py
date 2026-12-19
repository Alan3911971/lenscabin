import paramiko

ssh = paramiko.SSHClient()
ssh.set_missing_host_key_policy(paramiko.AutoAddPolicy())
ssh.connect('121.229.160.2', port=5366, username='root', key_filename=r'C:\Users\Administrator\.ssh\prod_deploy_key')

# 查看MySQL配置文件
print('查看MySQL配置文件...')
stdin, stdout, stderr = ssh.exec_command('cat /etc/my.cnf 2>/dev/null || cat /etc/mysql/my.cnf 2>/dev/null || find /www -name "my.cnf" -exec cat {} \\; 2>/dev/null | head -50')
print(stdout.read().decode())
print(stderr.read().decode())

# 查看应用配置文件中的数据库密码
print('查看应用配置文件中的数据库密码...')
stdin, stdout, stderr = ssh.exec_command('grep -r "password" /opt/lenscabin/config/ 2>/dev/null | head -20')
print(stdout.read().decode())
print(stderr.read().decode())

ssh.close()
