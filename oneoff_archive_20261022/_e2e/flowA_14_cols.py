# -*- coding: utf-8 -*-
"""查spectacle全部列确认加工字段"""
import paramiko
sql = """SHOW COLUMNS FROM lc_spectacle_order LIKE '%proces%';
SELECT id, order_no, status, processing_status, processing_progress, processor_name, processing_start_at, processing_completed_at FROM lc_spectacle_order WHERE id=103;
SELECT id, order_no, status, processing_status FROM lc_order WHERE order_no='LC17910403212771001';
"""
ssh = paramiko.SSHClient()
ssh.set_missing_host_key_policy(paramiko.AutoAddPolicy())
ssh.connect('121.229.160.2', port=5366, username='root',
            key_filename=r'C:\Users\Administrator\.ssh\lenscabin_5366_key', timeout=30)
sftp = ssh.open_sftp()
with sftp.file('/tmp/q15.sql', 'w') as f:
    f.write(sql)
sftp.close()
i, o, e = ssh.exec_command("mysql -ulenscabin_com -p${DB_PASSWORD:CHANGE_ME_SEE_SERVER} lenscabin_com < /tmp/q15.sql 2>&1", timeout=30)
print(o.read().decode('utf-8', 'replace'))
ssh.close()
