# -*- coding: utf-8 -*-
import paramiko

ssh = paramiko.SSHClient()
ssh.set_missing_host_key_policy(paramiko.AutoAddPolicy())
ssh.connect('121.229.160.2', port=5366, username='root', key_filename=r'C:\Users\Administrator\.ssh\lenscabin_5366_key')

sql = "SELECT id, account_name, account_type, active_flag, LEFT(ark_api_key,12) AS ark_prefix, LEFT(access_key,12) AS ak_prefix, model_name FROM lc_volc_account;"
cmd = "mysql -ulenscabin_com -p${DB_PASSWORD:CHANGE_ME_SEE_SERVER} lenscabin_com -e \"%s\"" % sql
stdin, stdout, stderr = ssh.exec_command(cmd, timeout=30)
out = stdout.read().decode('utf-8', errors='ignore')
err = stderr.read().decode('utf-8', errors='ignore')
print(out)
if err.strip():
    print('[stderr]', err.strip()[-400:])
ssh.close()
