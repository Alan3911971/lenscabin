# -*- coding: utf-8 -*-
"""查nginx日志"""
import paramiko
ssh = paramiko.SSHClient()
ssh.set_missing_host_key_policy(paramiko.AutoAddPolicy())
ssh.connect('121.229.160.2', port=5366, username='root',
            key_filename=r'C:\Users\Administrator\.ssh\lenscabin_5366_key', timeout=30)
cmds = [
    "ls -lt /var/log/nginx/ 2>/dev/null | head; ls -lt /www/server/nginx/logs/ 2>/dev/null | head; ls -lt /opt/lenscabin/nginx* 2>/dev/null | head",
    "grep -n 'refunds/receive' /var/log/nginx/access.log 2>/dev/null | tail -5",
    "grep -n 'refunds/receive' /www/server/nginx/logs/access.log 2>/dev/null | tail -5",
]
for c in cmds:
    i, o, e = ssh.exec_command(c, timeout=20)
    out = o.read().decode('utf-8', 'replace')
    print("===", c[:60], "===")
    print(out[-2000:] if len(out) > 2000 else out)
ssh.close()
