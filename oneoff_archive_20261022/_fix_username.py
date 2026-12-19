# -*- coding: utf-8 -*-
"""给用户32补username并确认密码hash"""
import paramiko
ssh = paramiko.SSHClient()
ssh.set_missing_host_key_policy(paramiko.AutoAddPolicy())
ssh.connect('121.229.160.2', port=5366, username='root',
            key_filename=r'C:\Users\Administrator\.ssh\lenscabin_5366_key', timeout=30)
i, o, e = ssh.exec_command("mysql -ulenscabin_com -p${DB_PASSWORD:CHANGE_ME_SEE_SERVER} lenscabin_com -e \"UPDATE lc_user SET username='13851918986' WHERE id=32 AND (username IS NULL OR username=''); SELECT id, username, phone, LEFT(password,10) pw FROM lc_user WHERE id=32;\" 2>/dev/null", timeout=30)
print(o.read().decode('utf-8', 'replace'))
ssh.close()
