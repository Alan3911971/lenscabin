# -*- coding: utf-8 -*-
"""查spring.log状态与wc"""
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
    print("OUT:", out[:2000] if out else "(empty)")
    print("ERR:", err[:300] if err else "")
    print()
run("ls -la /opt/lenscabin/logs/lenscabin-merchant/spring.log")
run("wc -l /opt/lenscabin/logs/lenscabin-merchant/spring.log")
run("tail -c 8000 /opt/lenscabin/logs/lenscabin-merchant/spring.log")
ssh.close()
