# -*- coding: utf-8 -*-
"""查sj.lenscabin.com完整nginx配置"""
import paramiko
ssh = paramiko.SSHClient()
ssh.set_missing_host_key_policy(paramiko.AutoAddPolicy())
ssh.connect('121.229.160.2', port=5366, username='root',
            key_filename=r'C:\Users\Administrator\.ssh\lenscabin_5366_key', timeout=20)
def run(c):
    i, o, e = ssh.exec_command(c, timeout=30)
    out = o.read().decode('utf-8', 'replace')
    print("$", c)
    print(out[:5000] if out else "(empty)")
    print()
run("nginx -T 2>/dev/null | awk '/server_name sj\\.lenscabin\\.com/,/^}/' | head -120")
ssh.close()
