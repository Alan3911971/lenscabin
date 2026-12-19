# -*- coding: utf-8 -*-
"""查merchant应用数据库配置"""
import paramiko
ssh = paramiko.SSHClient()
ssh.set_missing_host_key_policy(paramiko.AutoAddPolicy())
ssh.connect('121.229.160.2', port=5366, username='root',
            key_filename=r'C:\Users\Administrator\.ssh\lenscabin_5366_key', timeout=30)
def run(c):
    i, o, e = ssh.exec_command(c, timeout=30)
    out = o.read().decode('utf-8', 'replace')
    print("$", c)
    print(out[:2500] if out else "(empty)")
    print()
run("grep -iE 'datasource|url:|jdbc|username|password' /opt/lenscabin/config/application-factory-prod.yml | head -20")
run("grep -rn 'datasource\\|jdbc' /opt/lenscabin/config/application*.yml 2>/dev/null | head -30")
ssh.close()
