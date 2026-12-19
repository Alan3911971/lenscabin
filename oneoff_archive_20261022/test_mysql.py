import paramiko
ssh = paramiko.SSHClient()
ssh.set_missing_host_key_policy(paramiko.AutoAddPolicy())
ssh.connect('121.229.160.2', port=5366, username='root', key_filename=r'C:\Users\Administrator\.ssh\lenscabin_5366_key')
def q(cmd, t=60):
    i,o,e = ssh.exec_command(cmd, timeout=t)
    return o.read().decode('utf-8','ignore') + e.read().decode('utf-8','ignore')
print('UPDATE:', q("mysql -ulenscabin_com -p'${DB_PASSWORD:CHANGE_ME_SEE_SERVER}' lenscabin_com -e \"UPDATE lc_store_config SET config_value='false' WHERE config_key='feature_ai_tryon' AND store_id=1;\" 2>&1"), flush=True)
print('VERIFY:', q("mysql -ulenscabin_com -p'${DB_PASSWORD:CHANGE_ME_SEE_SERVER}' lenscabin_com -N -e \"SELECT id,config_key,config_value FROM lc_store_config WHERE config_key='feature_ai_tryon';\" 2>&1"), flush=True)
print('API:', q("curl -s 'http://127.0.0.1:8081/api/v1/store/config?storeId=1' 2>&1 | head -c 600"), flush=True)
ssh.close()
