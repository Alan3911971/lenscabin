# -*- coding: utf-8 -*-
"""查receive/17请求日志与403"""
import paramiko
ssh = paramiko.SSHClient()
ssh.set_missing_host_key_policy(paramiko.AutoAddPolicy())
ssh.connect('121.229.160.2', port=5366, username='root',
            key_filename=r'C:\Users\Administrator\.ssh\lenscabin_5366_key', timeout=30)
cmds = [
    "grep -n 'receive/17\\|receive\\\\/17\\|refunds/receive' /opt/lenscabin/logs/lenscabin-merchant/spring.log 2>/dev/null | tail -20",
    "grep -n '403\\|Forbidden\\|CSRF' /opt/lenscabin/logs/lenscabin-merchant/spring.log 2>/dev/null | tail -20",
    "grep -n 'receive' /opt/lenscabin/logs/api.log 2>/dev/null | tail -10",
]
for c in cmds:
    i, o, e = ssh.exec_command(c, timeout=25)
    out = o.read().decode('utf-8', 'replace')
    print("===", c[:70], "===")
    print(out[-2500:] if len(out) > 2500 else out)
ssh.close()
