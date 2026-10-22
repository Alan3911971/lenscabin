# -*- coding: utf-8 -*-
"""查表结构+订单数据（正确列名）"""
import paramiko

sql = """SHOW COLUMNS FROM lc_spectacle_order;
SHOW COLUMNS FROM lc_order;
SHOW COLUMNS FROM lc_payment_record;
"""
ssh = paramiko.SSHClient()
ssh.set_missing_host_key_policy(paramiko.AutoAddPolicy())
ssh.connect('121.229.160.2', port=5366, username='root',
            key_filename=r'C:\Users\Administrator\.ssh\lenscabin_5366_key', timeout=30)
sftp = ssh.open_sftp()
with sftp.file('/tmp/q4.sql', 'w') as f:
    f.write(sql)
sftp.close()
i, o, e = ssh.exec_command("mysql -ulenscabin_com -p${DB_PASSWORD:CHANGE_ME_SEE_SERVER} lenscabin_com < /tmp/q4.sql 2>&1", timeout=30)
print(o.read().decode('utf-8', 'replace'))
ssh.close()
