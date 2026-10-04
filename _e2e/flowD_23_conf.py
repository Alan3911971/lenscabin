# -*- coding: utf-8 -*-
"""查merchant应用完整配置"""
import paramiko
ssh = paramiko.SSHClient()
ssh.set_missing_host_key_policy(paramiko.AutoAddPolicy())
ssh.connect('121.229.160.2', port=5366, username='root',
            key_filename=r'C:\Users\Administrator\.ssh\lenscabin_5366_key', timeout=20)
def run(c):
    i, o, e = ssh.exec_command(c, timeout=30)
    out = o.read().decode('utf-8', 'replace')
    print("$", c)
    print(out[:4000] if out else "(empty)")
    print()
run("cat /opt/lenscabin/config/application-factory-prod.yml")
run("grep -rn 'logging\\|logback' /opt/lenscabin/config/ 2>/dev/null | head")
run("ls /opt/lenscabin/ | grep -i log")
ssh.close()
