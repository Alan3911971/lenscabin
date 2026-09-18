# -*- coding: utf-8 -*-
"""上传风格分类图到生产 uploads/categories/"""
import paramiko, os
ssh = paramiko.SSHClient()
ssh.set_missing_host_key_policy(paramiko.AutoAddPolicy())
ssh.connect("121.229.160.2", port=5366, username="root", key_filename=r"C:\Users\Administrator\.ssh\lenscabin_5366_key", timeout=30)
i,o,e = ssh.exec_command("mkdir -p /www/wwwroot/lenscabin.com/uploads/categories")
o.read()
sftp = ssh.open_sftp()
files = ["cat_optical.jpg","cat_sunglass.jpg","cat_blue.jpg","cat_kids.jpg"]
for f in files:
    local = rf"D:\workspace-java\lenscabin-platform\cats_{f}"
    remote = f"/www/wwwroot/lenscabin.com/uploads/categories/{f}"
    sftp.put(local, remote)
    print("uploaded", remote)
sftp.close()
i,o,e = ssh.exec_command("ls -la /www/wwwroot/lenscabin.com/uploads/categories/")
print(o.read().decode("utf-8","replace"))
ssh.close()
print("DONE")
