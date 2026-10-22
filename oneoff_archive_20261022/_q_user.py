# -*- coding: utf-8 -*-
"""查C端测试账号"""
import paramiko
ssh = paramiko.SSHClient()
ssh.set_missing_host_key_policy(paramiko.AutoAddPolicy())
ssh.connect('121.229.160.2', port=5366, username='root',
            key_filename=r'C:\Users\Administrator\.ssh\lenscabin_5366_key', timeout=30)
i, o, e = ssh.exec_command("mysql -ulenscabin_com -p${DB_PASSWORD:CHANGE_ME_SEE_SERVER} lenscabin_com -e \"SELECT id, username, phone, openid, role, status, created_at FROM lc_user ORDER BY id DESC LIMIT 12;\" 2>/dev/null", timeout=30)
print(o.read().decode('utf-8', 'replace'))
ssh.close()
