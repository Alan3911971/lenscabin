import paramiko

ssh = paramiko.SSHClient()
ssh.set_missing_host_key_policy(paramiko.AutoAddPolicy())
ssh.connect('121.229.160.2', port=5366, username='root', key_filename=r'C:\Users\Administrator\.ssh\prod_deploy_key')

# 查看jar包的修改时间和大小
print("=== 查看jar包的修改时间和大小 ===")
cmd = "ls -la /opt/lenscabin/mod-admin.jar"
stdin, stdout, stderr = ssh.exec_command(cmd)
print(stdout.read().decode())
print(stderr.read().decode())

# 查看jar包中的模板文件
print("\n=== 查看jar包中的模板文件 ===")
cmd = "unzip -l /opt/lenscabin/mod-admin.jar | grep volc-accounts"
stdin, stdout, stderr = ssh.exec_command(cmd)
print(stdout.read().decode())
print(stderr.read().decode())

# 查看最近的日志
print("\n=== 查看最近的日志（最后50行）===")
cmd = "tail -50 /opt/lenscabin/logs/admin.log"
stdin, stdout, stderr = ssh.exec_command(cmd)
print(stdout.read().decode())
print(stderr.read().decode())

ssh.close()
print("\n完成！")
