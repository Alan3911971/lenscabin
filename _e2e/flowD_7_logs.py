# -*- coding: utf-8 -*-
"""找并查应用日志"""
import paramiko
ssh = paramiko.SSHClient()
ssh.set_missing_host_key_policy(paramiko.AutoAddPolicy())
ssh.connect('121.229.160.2', port=5366, username='root',
            key_filename=r'C:\Users\Administrator\.ssh\lenscabin_5366_key', timeout=30)
cmds = [
    "ls -lt /opt/lenscabin/logs/ 2>/dev/null | head -20",
    "ls -lt /opt/lenscabin/*.log 2>/dev/null | head -10",
    "find /opt/lenscabin -name '*.log' -mmin -60 2>/dev/null | head -10",
]
for c in cmds:
    i, o, e = ssh.exec_command(c, timeout=20)
    print("===", c, "===")
    print(o.read().decode('utf-8', 'replace')[:1500])
    print(e.read().decode('utf-8', 'replace')[:300])
ssh.close()
