# -*- coding: utf-8 -*-
"""查receive请求的audit与refund日志(全量grep)"""
import paramiko
ssh = paramiko.SSHClient()
ssh.set_missing_host_key_policy(paramiko.AutoAddPolicy())
ssh.connect('121.229.160.2', port=5366, username='root',
            key_filename=r'C:\Users\Administrator\.ssh\lenscabin_5366_key', timeout=30)
def run(c):
    i, o, e = ssh.exec_command(c, timeout=40)
    out = o.read().decode('utf-8', 'replace')
    print("$", c)
    print(out[-3000:] if len(out) > 3000 else out)
    print()
run("grep -in 'receive' /opt/lenscabin/logs/lenscabin-merchant/spring.log | tail -20")
run("grep -in 'refund' /opt/lenscabin/logs/lenscabin-merchant/spring.log | tail -20")
run("grep -in 'refund' /opt/lenscabin/logs/lenscabin-merchant/spring.log.2026-10-03.0.gz | tail -20")
ssh.close()
