# -*- coding: utf-8 -*-
"""查小程序微信配置(输出到文件)"""
import paramiko, io, sys
outp = io.StringIO()
ssh = paramiko.SSHClient()
ssh.set_missing_host_key_policy(paramiko.AutoAddPolicy())
ssh.connect('121.229.160.2', port=5366, username='root',
            key_filename=r'C:\Users\Administrator\.ssh\lenscabin_5366_key', timeout=20)
sql = "SHOW TABLES LIKE 'lc_store_wechat%';\nSELECT * FROM lc_store_wechat_config LIMIT 5;\n"
sftp = ssh.open_sftp()
with sftp.file('/tmp/qd7.sql', 'w') as f:
    f.write(sql)
sftp.close()
i, o, e = ssh.exec_command("mysql -ulenscabin_com -p${DB_PASSWORD:CHANGE_ME_SEE_SERVER} lenscabin_com < /tmp/qd7.sql 2>&1", timeout=25)
outp.write(o.read().decode('utf-8', 'replace'))
outp.write("\nSTDERR:\n" + e.read().decode('utf-8', 'replace'))
ssh.close()
with open(r'D:\workspace-java\lenscabin-platform\_e2e\flowE_out.txt', 'w', encoding='utf-8') as f:
    f.write(outp.getvalue())
print("DONE")
