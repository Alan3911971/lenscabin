# -*- coding: utf-8 -*-
"""查spring.log最后30行（行数版）"""
import paramiko
ssh = paramiko.SSHClient()
ssh.set_missing_host_key_policy(paramiko.AutoAddPolicy())
ssh.connect('121.229.160.2', port=5366, username='root',
            key_filename=r'C:\Users\Administrator\.ssh\lenscabin_5366_key', timeout=30)
i, o, e = ssh.exec_command("tail -30 /opt/lenscabin/logs/lenscabin-merchant/spring.log 2>/dev/null", timeout=25)
print(o.read().decode('utf-8', 'replace'))
ssh.close()
