# -*- coding: utf-8 -*-
"""看异常头部"""
import paramiko
ssh = paramiko.SSHClient()
ssh.set_missing_host_key_policy(paramiko.AutoAddPolicy())
ssh.connect('121.229.160.2', port=5366, username='root',
            key_filename=r'C:\Users\Administrator\.ssh\lenscabin_5366_key', timeout=30)
i, o, e = ssh.exec_command("grep -n 'Exception\\|ERROR\\|Error\\|Caused by' /opt/lenscabin/logs/lenscabin-merchant/spring.log 2>/dev/null | tail -30", timeout=25)
out = o.read().decode('utf-8', 'replace')
print("EXC LINES:")
for ln in out.split('\n'):
    print(ln[:400])
ssh.close()
