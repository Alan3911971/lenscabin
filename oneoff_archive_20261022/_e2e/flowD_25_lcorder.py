# -*- coding: utf-8 -*-
"""查lc_order双表"""
import paramiko
ssh = paramiko.SSHClient()
ssh.set_missing_host_key_policy(paramiko.AutoAddPolicy())
ssh.connect('121.229.160.2', port=5366, username='root',
            key_filename=r'C:\Users\Administrator\.ssh\lenscabin_5366_key', timeout=20)
sql = "SELECT id,order_no,status FROM lc_order WHERE id=103;\nSELECT id,order_no,status FROM lc_order WHERE order_no='LC17910403212771001';\n"
sftp = ssh.open_sftp()
with sftp.file('/tmp/qd6.sql', 'w') as f:
    f.write(sql)
sftp.close()
i, o, e = ssh.exec_command("mysql -ulenscabin_com -p${DB_PASSWORD:CHANGE_ME_SEE_SERVER} lenscabin_com < /tmp/qd6.sql 2>&1", timeout=25)
print(o.read().decode('utf-8', 'replace'))
ssh.close()
