# -*- coding: utf-8 -*-
"""验证流程B：充值支付后是否到账"""
import paramiko
sql = """SELECT id, store_id, quota_type, tryon_amount, total_amount, payment_status, remark, created_at
FROM lc_store_quota_purchase ORDER BY id DESC LIMIT 5;
SELECT store_id, quota_type, balance, total_recharged, total_consumed FROM lc_store_quota_tryon WHERE store_id=1;
"""
ssh = paramiko.SSHClient()
ssh.set_missing_host_key_policy(paramiko.AutoAddPolicy())
ssh.connect('121.229.160.2', port=5366, username='root',
            key_filename=r'C:\Users\Administrator\.ssh\lenscabin_5366_key', timeout=30)
sftp = ssh.open_sftp()
with sftp.file('/tmp/qb1.sql', 'w') as f:
    f.write(sql)
sftp.close()
i, o, e = ssh.exec_command("mysql -ulenscabin_com -p${DB_PASSWORD:CHANGE_ME_SEE_SERVER} lenscabin_com < /tmp/qb1.sql 2>&1", timeout=30)
print(o.read().decode('utf-8', 'replace'))
ssh.close()
