# -*- coding: utf-8 -*-
"""查payment_record最近记录 + 日志（精简）"""
import paramiko, sys

ssh = paramiko.SSHClient()
ssh.set_missing_host_key_policy(paramiko.AutoAddPolicy())
ssh.connect('121.229.160.2', port=5366, username='root',
            key_filename=r'C:\Users\Administrator\.ssh\lenscabin_5366_key', timeout=30)

def run(cmd, t=30):
    i, o, e = ssh.exec_command(cmd, timeout=t)
    out = o.read().decode('utf-8', 'replace')
    err = e.read().decode('utf-8', 'replace')
    return out, err

# 1. payment_record
sql = "SELECT id, order_id, out_trade_no, amount, status, paid_at, platform, LEFT(ticket_no,20) ticket, created_at FROM lc_payment_record ORDER BY id DESC LIMIT 8;"
sftp = ssh.open_sftp()
with sftp.file('/tmp/q7.sql', 'w') as f:
    f.write(sql + "\n")
sftp.close()
out, err = run("mysql -ulenscabin_com -p${DB_PASSWORD:CHANGE_ME_SEE_SERVER} lenscabin_com < /tmp/q7.sql 2>&1")
print("== payment_record ==")
print(out)

# 2. 常见日志目录
out, err = run("ls -t /opt/*/logs/*.log /opt/*/log/*.log /var/log/lenscabin* 2>/dev/null | head -8")
print("== 日志路径 ==")
print(out or "(none)")

out, err = run("ps aux | grep -i java | grep -v grep | awk '{print $NF}' | head -5")
print("== java进程 ==")
print(out or "(none)")

out, err = run("ss -ltnp 2>/dev/null | grep -E ':8080|:8081|:8090|:8443|:5366' | head -8")
print("== 监听端口 ==")
print(out or "(none)")
ssh.close()
