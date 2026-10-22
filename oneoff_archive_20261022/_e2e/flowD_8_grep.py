# -*- coding: utf-8 -*-
"""查退款相关日志"""
import paramiko
ssh = paramiko.SSHClient()
ssh.set_missing_host_key_policy(paramiko.AutoAddPolicy())
ssh.connect('121.229.160.2', port=5366, username='root',
            key_filename=r'C:\Users\Administrator\.ssh\lenscabin_5366_key', timeout=30)
cmds = [
    "grep -n 'refund\|退款\|receive/17\|RefundService' /opt/lenscabin/logs/lenscabin-merchant/spring.log 2>/dev/null | tail -40",
    "grep -n 'refund\|退款' /opt/lenscabin/logs/api.log 2>/dev/null | tail -20",
]
for c in cmds:
    i, o, e = ssh.exec_command(c, timeout=25)
    out = o.read().decode('utf-8', 'replace')
    print("===", c[:60], "===")
    print(out[-3500:] if len(out) > 3500 else out)
ssh.close()
