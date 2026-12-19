import paramiko

ssh = paramiko.SSHClient()
ssh.set_missing_host_key_policy(paramiko.AutoAddPolicy())
ssh.connect('121.229.160.2', port=5366, username='root', key_filename=r'C:\Users\Administrator\.ssh\prod_deploy_key')

# 执行SQL脚本，添加balance和balance_updated_at字段
print("=== 执行SQL脚本，添加balance和balance_updated_at字段 ===")
cmd = "mysql -u lenscabin_com -p'${DB_PASSWORD:CHANGE_ME_SEE_SERVER}' lenscabin_com -e \"ALTER TABLE lc_volc_account ADD COLUMN balance VARCHAR(20) COMMENT '账号余额（元）' AFTER last_used_at;\""
stdin, stdout, stderr = ssh.exec_command(cmd)
print(stdout.read().decode())
print(stderr.read().decode())

cmd = "mysql -u lenscabin_com -p'${DB_PASSWORD:CHANGE_ME_SEE_SERVER}' lenscabin_com -e \"ALTER TABLE lc_volc_account ADD COLUMN balance_updated_at DATETIME COMMENT '余额最后更新时间' AFTER balance;\""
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
