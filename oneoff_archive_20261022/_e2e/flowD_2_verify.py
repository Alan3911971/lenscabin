# -*- coding: utf-8 -*-
"""验证退款单+AIC端列表"""
import paramiko, sys, json
sys.path.insert(0, r'D:\workspace-java\lenscabin-platform\_e2e')
from api_client import call

sql = """SHOW COLUMNS FROM lc_store_refund;
SELECT * FROM lc_store_refund WHERE id=17\G"""
ssh = paramiko.SSHClient()
ssh.set_missing_host_key_policy(paramiko.AutoAddPolicy())
ssh.connect('121.229.160.2', port=5366, username='root',
            key_filename=r'C:\Users\Administrator\.ssh\lenscabin_5366_key', timeout=30)
sftp = ssh.open_sftp()
with sftp.file('/tmp/qd1.sql', 'w') as f:
    f.write(sql)
sftp.close()
i, o, e = ssh.exec_command("mysql -ulenscabin_com -p${DB_PASSWORD:CHANGE_ME_SEE_SERVER} lenscabin_com < /tmp/qd1.sql 2>&1", timeout=30)
print("=== DB ===")
print(o.read().decode('utf-8', 'replace'))

print("=== C端售后列表 ===")
st, d = call('GET', '/api/v1/aftersale/list?phone=13851918986&storeId=1', timeout=30)
print(st, json.dumps(d, ensure_ascii=False)[:800])
ssh.close()
