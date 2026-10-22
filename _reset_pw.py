# -*- coding: utf-8 -*-
"""重置测试用户密码为123456"""
import paramiko
ssh = paramiko.SSHClient()
ssh.set_missing_host_key_policy(paramiko.AutoAddPolicy())
ssh.connect('121.229.160.2', port=5366, username='root',
            key_filename=r'C:\Users\Administrator\.ssh\lenscabin_5366_key', timeout=30)
i, o, e = ssh.exec_command("mysql -ulenscabin_com -p${DB_PASSWORD:CHANGE_ME_SEE_SERVER} lenscabin_com -e \"UPDATE lc_user SET password='$2b$10$oyoW8ZHb9QghxSBNo3RwZ.G7lqdYWZ4qnHeNF0Ut.VfbdcocCCvDK', updated_at=NOW() WHERE id=32; SELECT id, phone, role FROM lc_user WHERE id=32;\" 2>/dev/null", timeout=30)
print(o.read().decode('utf-8', 'replace'))
ssh.close()
