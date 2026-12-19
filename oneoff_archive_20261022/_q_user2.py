# -*- coding: utf-8 -*-
"""查用户表密码字段与测试用户"""
import paramiko
ssh = paramiko.SSHClient()
ssh.set_missing_host_key_policy(paramiko.AutoAddPolicy())
ssh.connect('121.229.160.2', port=5366, username='root',
            key_filename=r'C:\Users\Administrator\.ssh\lenscabin_5366_key', timeout=30)
def run(cmd, t=30):
    i, o, e = ssh.exec_command(cmd, timeout=t)
    print(o.read().decode('utf-8', 'replace').strip()[:2000]); print()
run("mysql -ulenscabin_com -p${DB_PASSWORD:CHANGE_ME_SEE_SERVER} lenscabin_com -e \"SHOW COLUMNS FROM lc_user;\" 2>/dev/null")
run("mysql -ulenscabin_com -p${DB_PASSWORD:CHANGE_ME_SEE_SERVER} lenscabin_com -e \"SELECT id, username, phone, password, role FROM lc_user WHERE id IN (14,15,16,43) OR phone IN ('13800000002','13800000003','13800000004','13900001111');\" 2>/dev/null")
ssh.close()
