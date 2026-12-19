# -*- coding: utf-8 -*-
"""查TK17退款单状态"""
import paramiko
sql = """SELECT id, order_id, status, refund_amount, transaction_id, refund_transaction_id, return_shipped_at, return_received_at, handled_by, updated_at FROM lc_store_refund WHERE id=17;
SELECT status FROM lc_spectacle_order WHERE id=103;
"""
ssh = paramiko.SSHClient()
ssh.set_missing_host_key_policy(paramiko.AutoAddPolicy())
ssh.connect('121.229.160.2', port=5366, username='root',
            key_filename=r'C:\Users\Administrator\.ssh\lenscabin_5366_key', timeout=30)
sftp = ssh.open_sftp()
with sftp.file('/tmp/qd2.sql', 'w') as f:
    f.write(sql)
sftp.close()
i, o, e = ssh.exec_command("mysql -ulenscabin_com -p${DB_PASSWORD:CHANGE_ME_SEE_SERVER} lenscabin_com < /tmp/qd2.sql 2>&1", timeout=30)
print(o.read().decode('utf-8', 'replace'))
ssh.close()
