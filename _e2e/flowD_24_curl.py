# -*- coding: utf-8 -*-
"""本机curl测receive路由"""
import paramiko
ssh = paramiko.SSHClient()
ssh.set_missing_host_key_policy(paramiko.AutoAddPolicy())
ssh.connect('121.229.160.2', port=5366, username='root',
            key_filename=r'C:\Users\Administrator\.ssh\lenscabin_5366_key', timeout=20)
def run(c, tout=30):
    i, o, e = ssh.exec_command(c, timeout=tout)
    out = o.read().decode('utf-8', 'replace')
    err = e.read().decode('utf-8', 'replace')
    print("$", c)
    print("OUT:", out[:2500] if out else "(empty)")
    print("ERR:", err[:400] if err else "")
    print()
run("curl -s -o /dev/null -w '%{http_code} %{redirect_url}' -X POST http://127.0.0.1:8090/merchant/refunds/receive/17 2>&1")
run("curl -s -o /dev/null -w '%{http_code} %{redirect_url}' http://127.0.0.1:8090/merchant/refunds 2>&1")
ssh.close()
