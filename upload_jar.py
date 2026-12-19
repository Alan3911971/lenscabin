import paramiko
import os

# SSH连接信息
hostname = '121.229.160.2'
port = 5366
username = 'root'
key_path = os.path.expanduser('~/.ssh/lenscabin_5366_key')

# 本地文件和远程文件
local_file = r'D:\workspace-java\lenscabin-platform\mod-site-api\target\mod-site-api-1.0.0-SNAPSHOT.jar'
remote_file = '/opt/lenscabin/mod-site-api.jar'

print(f'正在连接 {hostname}:{port}...')

# 创建SSH客户端
ssh = paramiko.SSHClient()
ssh.set_missing_host_key_policy(paramiko.AutoAddPolicy())

# 加载私钥
private_key = paramiko.Ed25519Key.from_private_key_file(key_path)

# 连接
ssh.connect(hostname, port=port, username=username, pkey=private_key, timeout=30)
print('SSH连接成功！')

# 创建SFTP客户端
sftp = ssh.open_sftp()

# 上传文件
print(f'正在上传文件: {local_file} -> {remote_file}')
file_size = os.path.getsize(local_file)
print(f'文件大小: {file_size / 1024 / 1024:.2f} MB')

sftp.put(local_file, remote_file)
print('文件上传成功！')

# 关闭连接
sftp.close()
ssh.close()
print('连接已关闭。')
