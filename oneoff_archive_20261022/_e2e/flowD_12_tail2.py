# -*- coding: utf-8 -*-
"""看spring.log最新全部行（不筛选）"""
import paramiko
ssh = paramiko.SSHClient()
ssh.set_missing_host_key_policy(paramiko.AutoAddPolicy())
ssh.connect('121.229.160.2', port=5366, username='root',
            key_filename=r'C:\Users\Administrator\.ssh\lenscabin_5366_key', timeout=30)
i, o, e = ssh.exec_command("tail -c 200000 /opt/lenscabin/logs/lenscabin-merchant/spring.log 2>/dev/null", timeout=25)
out = o.read().decode('utf-8', 'replace')
lines = out.split('\n')
print("TAIL 40 LINES:")
for ln in lines[-40:]:
    print(ln[:350])
ssh.close()
