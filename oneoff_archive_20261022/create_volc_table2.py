import paramiko

ssh = paramiko.SSHClient()
ssh.set_missing_host_key_policy(paramiko.AutoAddPolicy())
ssh.connect('121.229.160.2', port=5366, username='root', key_filename=r'C:\Users\Administrator\.ssh\prod_deploy_key')

# 上传SQL文件
print('上传SQL文件...')
sftp = ssh.open_sftp()
sftp.put(r'D:\workspace-java\lenscabin-platform\db\migration_volc_account_001.sql', '/tmp/migration_volc_account_001.sql')
sftp.close()

# 执行SQL
print('执行建表SQL...')
cmd = "mysql -uroot -p'${DB_PASSWORD:CHANGE_ME_SEE_SERVER}' lenscabin < /tmp/migration_volc_account_001.sql"
stdin, stdout, stderr = ssh.exec_command(cmd)
print(stdout.read().decode())
print(stderr.read().decode())

# 验证表是否创建成功
print('验证表是否创建成功...')
cmd = "mysql -uroot -p'${DB_PASSWORD:CHANGE_ME_SEE_SERVER}' lenscabin -e \"SHOW TABLES LIKE 'lc_volc_account';\""
stdin, stdout, stderr = ssh.exec_command(cmd)
print(stdout.read().decode())
print(stderr.read().decode())

ssh.close()
print('建表完成！')
