# -*- coding: utf-8 -*-
"""查 saas.lenscabin.com 完整 server 块"""
import paramiko, io

cli = paramiko.SSHClient()
cli.set_missing_host_key_policy(paramiko.AutoAddPolicy())
cli.connect('121.229.160.2', port=5366, username='root',
            key_filename=r'C:\Users\Administrator\.ssh\lenscabin_5366_key', timeout=30)

i, o, e = cli.exec_command("nginx -T 2>/dev/null | awk '/server_name saas.lenscabin.com/,/^}/' ", timeout=30)
r = o.read().decode('utf-8','replace')
with io.open(r"D:\workspace-java\lenscabin-platform\_e2e\nginx_saas.txt","w",encoding="utf-8") as f:
    f.write(r)
cli.close()
print(r[:3000])
