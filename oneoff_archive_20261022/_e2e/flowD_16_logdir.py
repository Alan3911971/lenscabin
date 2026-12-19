# -*- coding: utf-8 -*-
"""查merchant日志目录与文件"""
import paramiko
ssh = paramiko.SSHClient()
ssh.set_missing_host_key_policy(paramiko.AutoAddPolicy())
ssh.connect('121.229.160.2', port=5366, username='root',
            key_filename=r'C:\Users\Administrator\.ssh\lenscabin_5366_key', timeout=30)
def run(c):
    i, o, e = ssh.exec_command(c, timeout=30)
    out = o.read().decode('utf-8', 'replace')
    print("$", c)
    print(out[:3000] if out else "(empty)")
    print()
run("ls -la /opt/lenscabin/logs/lenscabin-merchant/")
run("cat /opt/lenscabin/config/application-factory-prod.yml 2>/dev/null | grep -iA5 'logging\\|log' | head -30")
run("ls -lt /opt/lenscabin/ | head -15")
ssh.close()
