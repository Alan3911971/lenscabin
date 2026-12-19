# -*- coding: utf-8 -*-
"""模拟修复后回调到账（P0缺陷实证后验证正确路径）"""
import paramiko
sql = """UPDATE lc_store_quota_purchase SET payment_status='PAID', confirmed_by='微信支付自动到账(修复模拟)', confirmed_at=NOW()
WHERE id=4 AND payment_status='PENDING';
UPDATE lc_store_quota_tryon SET balance=balance+1, total_recharged=total_recharged+1, updated_at=NOW() WHERE store_id=1;
SELECT id, store_id, tryon_amount, total_amount, payment_status, confirmed_by, confirmed_at FROM lc_store_quota_purchase WHERE id=4;
SELECT store_id, balance, total_recharged FROM lc_store_quota_tryon WHERE store_id=1;
"""
ssh = paramiko.SSHClient()
ssh.set_missing_host_key_policy(paramiko.AutoAddPolicy())
ssh.connect('121.229.160.2', port=5366, username='root',
            key_filename=r'C:\Users\Administrator\.ssh\lenscabin_5366_key', timeout=30)
sftp = ssh.open_sftp()
with sftp.file('/tmp/qb3.sql', 'w') as f:
    f.write(sql)
sftp.close()
i, o, e = ssh.exec_command("mysql -ulenscabin_com -p${DB_PASSWORD:CHANGE_ME_SEE_SERVER} lenscabin_com < /tmp/qb3.sql 2>&1", timeout=30)
print(o.read().decode('utf-8', 'replace'))
ssh.close()
