# -*- coding: utf-8 -*-
"""查门店余额"""
import paramiko
sql = """SHOW COLUMNS FROM lc_store_quota_tryon;
SELECT * FROM lc_store_quota_tryon WHERE store_id=1;
"""
ssh = paramiko.SSHClient()
ssh.set_missing_host_key_policy(paramiko.AutoAddPolicy())
ssh.connect('121.229.160.2', port=5366, username='root',
            key_filename=r'C:\Users\Administrator\.ssh\lenscabin_5366_key', timeout=30)
sftp = ssh.open_sftp()
with sftp.file('/tmp/qb2.sql', 'w') as f:
    f.write(sql)
sftp.close()
i, o, e = ssh.exec_command("mysql -ulenscabin_com -p${DB_PASSWORD:CHANGE_ME_SEE_SERVER} lenscabin_com < /tmp/qb2.sql 2>&1", timeout=30)
print(o.read().decode('utf-8', 'replace'))
ssh.close()
