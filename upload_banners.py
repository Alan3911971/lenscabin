# -*- coding: utf-8 -*-
"""上传轮播图到生产"""
import paramiko, os

HOST = "121.229.160.2"; PORT = 5366
KEY = r"C:\Users\Administrator\.ssh\lenscabin_5366_key"
LOCAL_DIR = r"D:\workspace-java\lenscabin-platform"
REMOTE_DIR = "/www/wwwroot/lenscabin.com/uploads/banners"

ssh = paramiko.SSHClient()
ssh.set_missing_host_key_policy(paramiko.AutoAddPolicy())
ssh.connect(HOST, port=PORT, username="root", key_filename=KEY, timeout=30)

# 建目录
i,o,e = ssh.exec_command(f"mkdir -p {REMOTE_DIR}")
o.read()
sftp = ssh.open_sftp()
for n in range(1, 7):
    local = os.path.join(LOCAL_DIR, f"banners_banner{n}.jpg")
    remote = f"{REMOTE_DIR}/banner{n}.jpg"
    sftp.put(local, remote)
    print("uploaded", remote)
sftp.close()

# 验证
i,o,e = ssh.exec_command(f"ls -la {REMOTE_DIR}/")
print(o.read().decode("utf-8","replace"))
ssh.close()
print("DONE")
