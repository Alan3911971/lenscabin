# -*- coding: utf-8 -*-
"""核查2: 修正列名"""
import paramiko
ssh = paramiko.SSHClient()
ssh.set_missing_host_key_policy(paramiko.AutoAddPolicy())
ssh.connect('121.229.160.2', port=5366, username='root',
            key_filename=r'C:\Users\Administrator\.ssh\lenscabin_5366_key', timeout=30)
sql = """
SHOW COLUMNS FROM lc_tryon_record;
SELECT id, customer_id, store_id, device_sn, frame_name, result_image FROM lc_tryon_record WHERE id=96;
SHOW COLUMNS FROM lc_quota_consumption;
SELECT * FROM lc_quota_consumption WHERE id BETWEEN 96 AND 105 ORDER BY id;
SELECT id, order_id, out_trade_no, platform, amount, status FROM lc_payment_record WHERE order_id IN (97,103);
SELECT COUNT(*) AS order97_103 FROM lc_payment_record WHERE order_id IN (97,103);
SELECT COUNT(*) AS refunds_total FROM lc_store_refund;
SELECT COUNT(*) AS orders_103 FROM lc_spectacle_order WHERE id=103;
"""
sftp = ssh.open_sftp()
with sftp.file('/tmp/clean0c.sql', 'w') as f:
    f.write(sql)
sftp.close()
stdin, stdout, stderr = ssh.exec_command("mysql -ulenscabin_com -p${DB_PASSWORD:CHANGE_ME_SEE_SERVER} lenscabin_com < /tmp/clean0c.sql 2>&1", timeout=60)
stdout.channel.recv_exit_status()
out = stdout.read().decode('utf-8', 'replace')
with open(r'D:\workspace-java\lenscabin-platform\_e2e\clean_check.txt', 'w', encoding='utf-8') as f:
    f.write(out)
print("DONE")
ssh.close()
