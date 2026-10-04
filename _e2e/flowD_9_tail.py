# -*- coding: utf-8 -*-
"""看merchant日志尾部"""
import paramiko
ssh = paramiko.SSHClient()
ssh.set_missing_host_key_policy(paramiko.AutoAddPolicy())
ssh.connect('121.229.160.2', port=5366, username='root',
            key_filename=r'C:\Users\Administrator\.ssh\lenscabin_5366_key', timeout=30)
i, o, e = ssh.exec_command("tail -c 300000 /opt/lenscabin/logs/lenscabin-merchant/spring.log 2>/dev/null", timeout=25)
out = o.read().decode('utf-8', 'replace')
# 找最近 60 行里含 refund/退款/receive 的
lines = out.split('\n')
hits = [ln for ln in lines if 'refund' in ln.lower() or '退款' in ln or 'receive' in ln.lower()]
print("HITS:", len(hits))
for ln in hits[-25:]:
    print(ln[:400])
print("=== TAIL 15 ===")
for ln in lines[-15:]:
    print(ln[:300])
ssh.close()
