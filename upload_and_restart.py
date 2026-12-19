import paramiko
import os

# 服务器配置
host = "121.229.160.2"
port = 5366
username = "root"
key_path = r"C:\Users\Administrator\.ssh\prod_deploy_key"

# 本地文件路径
local_file = r"D:\workspace-java\lenscabin-platform\mod-site-api\target\mod-site-api-1.0.0-SNAPSHOT.jar"
remote_file = "/opt/lenscabin/mod-site-api.jar"

# 创建 SSH 客户端
ssh = paramiko.SSHClient()
ssh.set_missing_host_key_policy(paramiko.AutoAddPolicy())

# 连接服务器
private_key = paramiko.Ed25519Key.from_private_key_file(key_path)
ssh.connect(host, port=port, username=username, pkey=private_key)

print("Connected to server")

# 上传文件
sftp = ssh.open_sftp()
print(f"Uploading {local_file} to {remote_file}...")
sftp.put(local_file, remote_file)
print("Upload complete")

# 重启服务
print("Restarting lenscabin-api service...")
stdin, stdout, stderr = ssh.exec_command("systemctl restart lenscabin-api")
print(stdout.read().decode())
print(stderr.read().decode())

# 检查服务状态
print("Checking service status...")
stdin, stdout, stderr = ssh.exec_command("systemctl status lenscabin-api")
print(stdout.read().decode())

# 关闭连接
sftp.close()
ssh.close()

print("Done!")
