# -*- coding: utf-8 -*-
"""查nginx配置与merchant进程"""
import paramiko
ssh = paramiko.SSHClient()
ssh.set_missing_host_key_policy(paramiko.AutoAddPolicy())
ssh.connect('121.229.160.2', port=5366, username='root',
            key_filename=r'C:\Users\Administrator\.ssh\lenscabin_5366_key', timeout=30)
cmds = [
    "grep -rn 'sj.lenscabin' /etc/nginx/ /www/server/panel/vhost/nginx/ /opt/lenscabin/nginx/ 2>/dev/null | head -20",
    "ps aux | grep -i 'merchant\\|java' | grep -v grep | head -10",
]
for c in cmds:
    i, o, e = ssh.exec_command(c, timeout=25)
    out = o.read().decode('utf-8', 'replace')
    print("===", c[:60], "===")
    print(out[-2500:] if len(out) > 2500 else out)
ssh.close()
