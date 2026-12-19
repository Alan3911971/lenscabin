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
q1 = "SELECT id, site_id, phone, mini_openid, openid, union_id, nickname, created_at FROM lc_user WHERE phone='13851918986' OR mini_openid IS NOT NULL ORDER BY id DESC LIMIT 20;"
q2 = "SELECT id, site_id, user_id, consignee, phone, address, region, is_default, created_at FROM lc_address WHERE phone='13851918986' ORDER BY id DESC LIMIT 20;"
print('== users with 13851918986 or mini_openid ==')
print(run(SQL + '"' + q1 + '"'))
print('== addresses with 13851918986 ==')
print(run(SQL + '"' + q2 + '"'))
ssh.close()
