# -*- coding: utf-8 -*-
"""查nginx配置与进程(无输出排查)"""
import paramiko
ssh = paramiko.SSHClient()
ssh.set_missing_host_key_policy(paramiko.AutoAddPolicy())
ssh.connect('121.229.160.2', port=5366, username='root',
            key_filename=r'C:\Users\Administrator\.ssh\lenscabin_5366_key', timeout=30)
def run(c):
    i, o, e = ssh.exec_command(c, timeout=30)
    out = o.read().decode('utf-8', 'replace')
    err = e.read().decode('utf-8', 'replace')
    print("$", c)
    print("OUT:", out[:3000] if out else "(empty)")
    print("ERR:", err[:500] if err else "")
    print()
run("nginx -T 2>/dev/null | grep -A8 -B2 'server_name.*sj' | head -60")
run("ps -ef | grep -E 'java|merchant' | grep -v grep | head")
ssh.close()
