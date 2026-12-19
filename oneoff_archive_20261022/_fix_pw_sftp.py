# -*- coding: utf-8 -*-
"""通过SFTP传SQL修复密码hash（避开远端shell的$展开）"""
import paramiko

HASH = "$2a$10$oyoW8ZHb9QghxSBNo3RwZ.G7lqdYWZ4qnHeNF0Ut.VfbdcocCCvDK"
sql = ("UPDATE lc_user SET password='%s', updated_at=NOW() WHERE id=32;\n"
       "SELECT id, username, password FROM lc_user WHERE id=32;\n" % HASH)

ssh = paramiko.SSHClient()
ssh.set_missing_host_key_policy(paramiko.AutoAddPolicy())
ssh.connect('121.229.160.2', port=5366, username='root',
            key_filename=r'C:\Users\Administrator\.ssh\lenscabin_5366_key', timeout=30)
sftp = ssh.open_sftp()
with sftp.file('/tmp/fix_pw.sql', 'w') as f:
    f.write(sql)
sftp.close()
i, o, e = ssh.exec_command("mysql -ulenscabin_com -p${DB_PASSWORD:CHANGE_ME_SEE_SERVER} lenscabin_com < /tmp/fix_pw.sql 2>&1", timeout=30)
print(o.read().decode('utf-8', 'replace'))
ssh.close()
