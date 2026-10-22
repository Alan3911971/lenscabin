import paramiko

ssh = paramiko.SSHClient()
ssh.set_missing_host_key_policy(paramiko.AutoAddPolicy())
ssh.connect('121.229.160.2', port=5366, username='root', key_filename=r'C:\Users\Administrator\.ssh\prod_deploy_key')

# 更新已有账号的手机号
print("=== 更新已有账号的手机号 ===")
cmd = "mysql -u lenscabin_com -p'${DB_PASSWORD:CHANGE_ME_SEE_SERVER}' lenscabin_com -e \"UPDATE lc_volc_account SET account_phone='13851918986' WHERE account_name='主账号';\""
stdin, stdout, stderr = ssh.exec_command(cmd)
print(stdout.read().decode())
print(stderr.read().decode())

# 验证更新是否成功
print("\n=== 验证更新是否成功 ===")
cmd = "mysql -u lenscabin_com -p'${DB_PASSWORD:CHANGE_ME_SEE_SERVER}' lenscabin_com -e 'SELECT id, account_phone, account_name, account_type, active FROM lc_volc_account;'"
stdin, stdout, stderr = ssh.exec_command(cmd)
print(stdout.read().decode())
print(stderr.read().decode())

ssh.close()
print("\n完成！")
