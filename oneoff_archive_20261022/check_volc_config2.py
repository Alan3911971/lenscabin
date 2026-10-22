import paramiko

ssh = paramiko.SSHClient()
ssh.set_missing_host_key_policy(paramiko.AutoAddPolicy())
ssh.connect('121.229.160.2', port=5366, username='root', key_filename=r'C:\Users\Administrator\.ssh\prod_deploy_key')

# 查询火山账号表
print("=== 查询火山账号表 ===")
cmd = "mysql -u lenscabin_com -p'${DB_PASSWORD:CHANGE_ME_SEE_SERVER}' lenscabin_com -e 'SELECT id, account_name, account_type, active, status, ark_model, vision_model, region, created_at FROM lc_volc_account;'"
stdin, stdout, stderr = ssh.exec_command(cmd)
print(stdout.read().decode())
print(stderr.read().decode())

# 查询SaasConfig表中的火山配置
print("\n=== 查询SaasConfig表中的火山配置 ===")
cmd = "mysql -u lenscabin_com -p'${DB_PASSWORD:CHANGE_ME_SEE_SERVER}' lenscabin_com -e \"SELECT config_key, LEFT(config_value, 100) as config_value FROM lc_saas_config WHERE config_key LIKE '%huoshan%' OR config_key LIKE '%volc%' OR config_key LIKE '%ark%';\""
stdin, stdout, stderr = ssh.exec_command(cmd)
print(stdout.read().decode())
print(stderr.read().decode())

# 查看application-admin-prod.yml中的火山配置
print("\n=== 查看application-admin-prod.yml中的火山配置 ===")
cmd = "grep -i -A5 'huoshan\\|volc\\|ark' /opt/lenscabin/config/application-admin-prod.yml | head -50"
stdin, stdout, stderr = ssh.exec_command(cmd)
print(stdout.read().decode())
print(stderr.read().decode())

ssh.close()
