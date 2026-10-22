# -*- coding: utf-8 -*-
import paramiko
ssh = paramiko.SSHClient()
ssh.set_missing_host_key_policy(paramiko.AutoAddPolicy())
ssh.connect("121.229.160.2", port=5366, username="root", key_filename=r"C:\Users\Administrator\.ssh\lenscabin_5366_key", timeout=30)
i,o,e = ssh.exec_command("ls /www/wwwroot/lenscabin.com/uploads/ | head -50; echo '---products---'; ls /www/wwwroot/lenscabin.com/uploads/products 2>/dev/null | head -30")
print(o.read().decode("utf-8","replace"))
print(e.read().decode("utf-8","replace"))
ssh.close()
