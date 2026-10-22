# -*- coding: utf-8 -*-
"""确认DB密码hash并验证匹配"""
import paramiko, bcrypt

HASH = "$2a$10$oyoW8ZHb9QghxSBNo3RwZ.G7lqdYWZ4qnHeNF0Ut.VfbdcocCCvDK"
print("python bcrypt match(123456):", bcrypt.checkpw(b"123456", HASH.encode()))

ssh = paramiko.SSHClient()
ssh.set_missing_host_key_policy(paramiko.AutoAddPolicy())
ssh.connect('121.229.160.2', port=5366, username='root',
            key_filename=r'C:\Users\Administrator\.ssh\lenscabin_5366_key', timeout=30)
i, o, e = ssh.exec_command("mysql -ulenscabin_com -p${DB_PASSWORD:CHANGE_ME_SEE_SERVER} lenscabin_com -N -e \"SELECT password FROM lc_user WHERE id=32;\" 2>/dev/null", timeout=30)
dbhash = o.read().decode('utf-8', 'replace').strip()
print("DB hash len:", len(dbhash), "| repr:", repr(dbhash[:20]), "...", repr(dbhash[-10:]))
print("DB hash == 期望:", dbhash == HASH)
if dbhash != HASH:
    print("DB hash 与期望不一致，需要修复")
ssh.close()
