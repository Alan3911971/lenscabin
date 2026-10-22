# -*- coding: utf-8 -*-
"""查LC17910403212771001三表状态"""
import paramiko

sql = """SELECT 'spectacle' src, id, order_no, member_id, status, total_amount, actual_pay_amount, pay_time, delivery_mode, processing_status, processing_progress
FROM lc_spectacle_order WHERE order_no='LC17910403212771001';
SELECT 'order' src, id, order_no, user_id, status, total_amount, pay_time, transaction_id, fulfillment_type, processing_status, express_company, express_no
FROM lc_order WHERE order_no='LC17910403212771001';
SELECT id, order_id, out_trade_no, amount, status, paid_at, transaction_id, platform, ticket_no FROM lc_payment_record WHERE out_trade_no LIKE '%LC17910403212771001%';
"""
ssh = paramiko.SSHClient()
ssh.set_missing_host_key_policy(paramiko.AutoAddPolicy())
ssh.connect('121.229.160.2', port=5366, username='root',
            key_filename=r'C:\Users\Administrator\.ssh\lenscabin_5366_key', timeout=30)
sftp = ssh.open_sftp()
with sftp.file('/tmp/q5.sql', 'w') as f:
    f.write(sql)
sftp.close()
i, o, e = ssh.exec_command("mysql -ulenscabin_com -p${DB_PASSWORD:CHANGE_ME_SEE_SERVER} lenscabin_com < /tmp/q5.sql 2>&1", timeout=30)
print(o.read().decode('utf-8', 'replace'))
ssh.close()
