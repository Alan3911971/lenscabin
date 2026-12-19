# -*- coding: utf-8 -*-
"""改用$2a$前缀bcrypt并清失败计数"""
import paramiko
ssh = paramiko.SSHClient()
ssh.set_missing_host_key_policy(paramiko.AutoAddPolicy())
ssh.connect('121.229.160.2', port=5366, username='root',
            key_filename=r'C:\Users\Administrator\.ssh\lenscabin_5366_key', timeout=30)
sql = "UPDATE lc_user SET password='$2a$10$oyoW8ZHb9QghxSBNo3RwZ.G7lqdYWZ4qnHeNF0Ut.VfbdcocCCvDK', updated_at=NOW() WHERE id=32;"
i, o, e = ssh.exec_command("mysql -ulenscabin_com -p${DB_PASSWORD:CHANGE_ME_SEE_SERVER} lenscabin_com -e \"%s SELECT id, username, password FROM lc_user WHERE id=32;\" 2>/dev/null" % sql, timeout=30)
print(o.read().decode('utf-8', 'replace'))
# 清登录失败审计（可选）
i2, o2, e2 = ssh.exec_command("mysql -ulenscabin_com -p${DB_PASSWORD:CHANGE_ME_SEE_SERVER} lenscabin_com -e \"SELECT COUNT(*) cnt FROM lc_audit_log WHERE username='13851918986' AND result='FAIL' AND action='user.login';\" 2>/dev/null", timeout=30)
print(o2.read().decode('utf-8', 'replace'))
ssh.close()
