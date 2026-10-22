# -*- coding: utf-8 -*-
"""查payment_record最近记录 + 服务端支付日志"""
import paramiko

sql = """SELECT id, order_id, out_trade_no, amount, status, paid_at, platform, LEFT(ticket_no,20) ticket, created_at
FROM lc_payment_record ORDER BY id DESC LIMIT 8;
"""
ssh = paramiko.SSHClient()
ssh.set_missing_host_key_policy(paramiko.AutoAddPolicy())
ssh.connect('121.229.160.2', port=5366, username='root',
            key_filename=r'C:\Users\Administrator\.ssh\lenscabin_5366_key', timeout=30)
sftp = ssh.open_sftp()
with sftp.file('/tmp/q6.sql', 'w') as f:
    f.write(sql)
sftp.close()
i, o, e = ssh.exec_command("mysql -ulenscabin_com -p${DB_PASSWORD:CHANGE_ME_SEE_SERVER} lenscabin_com < /tmp/q6.sql 2>&1", timeout=30)
print("== payment_record ==")
print(o.read().decode('utf-8', 'replace'))

# 服务端日志：找支付回调相关
cmd = "ls -t /opt/lenscabin/logs/*.log 2>/dev/null | head -5; find / -maxdepth 4 -name '*.log' -path '*lenscabin*' 2>/dev/null | head -10"
i2, o2, e2 = ssh.exec_command(cmd, timeout=30)
print("== 日志文件 ==")
print(o2.read().decode('utf-8', 'replace'))
ssh.close()
