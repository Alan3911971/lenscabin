# -*- coding: utf-8 -*-
"""SFTP传SQL查双表"""
import paramiko

sql = """SELECT 'spectacle' src, id, order_no, customer_id, status, total_amount, payment_status
FROM lc_spectacle_order WHERE order_no='LC17910403212771001'
UNION ALL
SELECT 'order', id, order_no, user_id, status, total_amount, payment_status
FROM lc_order WHERE order_no='LC17910403212771001';
SHOW TABLES LIKE 'lc_%order%';
"""
ssh = paramiko.SSHClient()
ssh.set_missing_host_key_policy(paramiko.AutoAddPolicy())
ssh.connect('121.229.160.2', port=5366, username='root',
            key_filename=r'C:\Users\Administrator\.ssh\lenscabin_5366_key', timeout=30)
sftp = ssh.open_sftp()
with sftp.file('/tmp/q.sql', 'w') as f:
    f.write(sql)
sftp.close()
i, o, e = ssh.exec_command("mysql -ulenscabin_com -p${DB_PASSWORD:CHANGE_ME_SEE_SERVER} lenscabin_com < /tmp/q.sql 2>&1", timeout=30)
out = o.read().decode('utf-8', 'replace')
print(out)
ssh.close()
