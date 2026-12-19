import paramiko

ssh = paramiko.SSHClient()
ssh.set_missing_host_key_policy(paramiko.AutoAddPolicy())
ssh.connect('121.229.160.2', port=5366, username='root', key_filename=r'C:\Users\Administrator\.ssh\prod_deploy_key')

# 执行SQL脚本，添加account_phone字段
print("=== 执行SQL脚本，添加account_phone字段 ===")
cmd = "mysql -u lenscabin_com -p'${DB_PASSWORD:CHANGE_ME_SEE_SERVER}' lenscabin_com -e \"ALTER TABLE lc_volc_account ADD COLUMN account_phone VARCHAR(20) COMMENT '账号手机号' AFTER id;\""
stdin, stdout, stderr = ssh.exec_command(cmd)
print(stdout.read().decode())
print(stderr.read().decode())

# 验证字段是否添加成功
print("\n=== 验证字段是否添加成功 ===")
cmd = "mysql -u lenscabin_com -p'${DB_PASSWORD:CHANGE_ME_SEE_SERVER}' lenscabin_com -e 'DESCRIBE lc_volc_account;'"
stdin, stdout, stderr = ssh.exec_command(cmd)
print(stdout.read().decode())
print(stderr.read().decode())

ssh.close()
print("\n完成！")
