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
# 用户明示 13851918986 是当前微信用户(34)的号码 -> 补齐档案手机号
q = "UPDATE lc_user SET phone='13851918986', site_id=1 WHERE id=34; SELECT id, site_id, phone, openid, nickname FROM lc_user WHERE id=34;"
print(run(SQL + '"' + q + '"'))
ssh.close()
