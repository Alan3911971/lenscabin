import paramiko

# 服务器配置
host = "121.229.160.2"
port = 5366
username = "root"
key_path = r"C:\Users\Administrator\.ssh\prod_deploy_key"

# 创建 SSH 客户端
ssh = paramiko.SSHClient()
ssh.set_missing_host_key_policy(paramiko.AutoAddPolicy())

# 连接服务器
private_key = paramiko.Ed25519Key.from_private_key_file(key_path)
ssh.connect(host, port=port, username=username, pkey=private_key)

print("Connected to server")

# 查询商品表数据
print("查询 lc_merchant_product 表数据...")
stdin, stdout, stderr = ssh.exec_command("mysql -ulenscabin_com -plenscabin_com lenscabin_com -e 'SELECT id, name, retail_price, status, is_hot, is_new, is_recommend FROM lc_merchant_product LIMIT 20;'")
print(stdout.read().decode())
print(stderr.read().decode())

# 关闭连接
ssh.close()

print("Done!")
