# -*- coding: utf-8 -*-
import paramiko
ssh = paramiko.SSHClient()
ssh.set_missing_host_key_policy(paramiko.AutoAddPolicy())
ssh.connect('121.229.160.2', port=5366, username='root', key_filename=r'C:\Users\Administrator\.ssh\lenscabin_5366_key', timeout=30)
def run(cmd, wait=40):
    i,o,e = ssh.exec_command(cmd, timeout=wait)
    try: return o.read().decode('utf-8','replace').strip()
    except Exception as ex: return str(ex)
SQL = "mysql -ulenscabin_com -p${DB_PASSWORD:CHANGE_ME_SEE_SERVER} lenscabin_com -e "
q = "SELECT id, site_id, phone, mini_openid, openid, union_id, nickname, real_name, created_at FROM lc_user WHERE id IN (30,31,32,33,34,35) ORDER BY id;"
print(run(SQL + '"' + q + '"'))
q2 = "SELECT id, site_id, user_id, consignee, phone, address, is_default, created_at FROM lc_address ORDER BY id DESC LIMIT 10;"
print('== all recent addresses ==')
print(run(SQL + '"' + q2 + '"'))
ssh.close()
