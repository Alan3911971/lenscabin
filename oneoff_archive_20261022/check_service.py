import paramiko
ssh = paramiko.SSHClient()
ssh.set_missing_host_key_policy(paramiko.AutoAddPolicy())
ssh.connect('121.229.160.2', port=5366, username='root', key_filename=r'C:\Users\Administrator\.ssh\prod_deploy_key')
stdin, stdout, stderr = ssh.exec_command('curl -s -o /dev/null -w "%{http_code}" http://localhost:8089/admin/login')
print('服务状态码:', stdout.read().decode().strip())
stdin, stdout, stderr = ssh.exec_command('ps -ef | grep mod-admin.jar | grep -v grep')
print('进程:', stdout.read().decode().strip())
ssh.close()
