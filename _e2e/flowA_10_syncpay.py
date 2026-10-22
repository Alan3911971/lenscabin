# -*- coding: utf-8 -*-
"""同步spectacle表支付状态（修复模拟，缺陷已记录）"""
import paramiko
sql = """UPDATE lc_spectacle_order SET status='PAID', pay_time=NOW() WHERE order_no='LC17910403212771001';
UPDATE lc_order SET pay_time=NOW() WHERE order_no='LC17910403212771001';
SELECT 'spectacle' src, id, status, pay_time FROM lc_spectacle_order WHERE order_no='LC17910403212771001';
SELECT 'order' src, id, status, pay_time FROM lc_order WHERE order_no='LC17910403212771001';
"""
ssh = paramiko.SSHClient()
ssh.set_missing_host_key_policy(paramiko.AutoAddPolicy())
ssh.connect('121.229.160.2', port=5366, username='root',
            key_filename=r'C:\Users\Administrator\.ssh\lenscabin_5366_key', timeout=30)
sftp = ssh.open_sftp()
with sftp.file('/tmp/q11.sql', 'w') as f:
    f.write(sql)
sftp.close()
i, o, e = ssh.exec_command("mysql -ulenscabin_com -p${DB_PASSWORD:CHANGE_ME_SEE_SERVER} lenscabin_com < /tmp/q11.sql 2>&1", timeout=30)
print(o.read().decode('utf-8', 'replace'))
ssh.close()
