import paramiko

ssh = paramiko.SSHClient()
ssh.set_missing_host_key_policy(paramiko.AutoAddPolicy())
ssh.connect('121.229.160.2', port=5366, username='root', key_filename=r'C:\Users\Administrator\.ssh\prod_deploy_key')

# 读取SQL文件内容
with open(r'D:\workspace-java\lenscabin-platform\db\migration_volc_account_001.sql', 'r', encoding='utf-8') as f:
    sql_content = f.read()

# 执行SQL
print('执行建表SQL...')
cmd = "mysql -uroot -p'lenscabin2024' lenscabin -e \"" + sql_content.replace('"', '\\"') + "\""
stdin, stdout, stderr = ssh.exec_command(cmd)
print(stdout.read().decode())
print(stderr.read().decode())

# 验证表是否创建成功
print('验证表是否创建成功...')
stdin, stdout, stderr = ssh.exec_command("mysql -uroot -p'lenscabin2024' lenscabin -e \"SHOW TABLES LIKE 'lc_volc_account';\"")
print(stdout.read().decode())
print(stderr.read().decode())

ssh.close()
print('建表完成！')
