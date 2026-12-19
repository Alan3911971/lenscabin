# -*- coding: utf-8 -*-
"""验证发货+完成三端联动"""
import sys, time, json
sys.path.insert(0, r'D:\workspace-java\lenscabin-platform\_e2e')
from api_client import call
import paramiko

TOKEN = "site_32_%d" % int(time.time()*1000)

st, od = call('GET', '/api/v1/orders/list?page=1&limit=3', token=TOKEN)
if od.get('orders'):
    o = od['orders'][0]
    print("C端:", json.dumps({k: o.get(k) for k in ('id','orderNo','status','processingStatus','expressCompany','expressNo')}, ensure_ascii=False))

sql = """SELECT id, order_no, status, processing_status, express_company, express_no, arrived_at, submitted_at, completed_at FROM lc_spectacle_order WHERE id=103;
"""
ssh = paramiko.SSHClient()
ssh.set_missing_host_key_policy(paramiko.AutoAddPolicy())
ssh.connect('121.229.160.2', port=5366, username='root',
            key_filename=r'C:\Users\Administrator\.ssh\lenscabin_5366_key', timeout=30)
sftp = ssh.open_sftp()
with sftp.file('/tmp/q18.sql', 'w') as f:
    f.write(sql)
sftp.close()
i, o, e = ssh.exec_command("mysql -ulenscabin_com -p${DB_PASSWORD:CHANGE_ME_SEE_SERVER} lenscabin_com < /tmp/q18.sql 2>&1", timeout=30)
print("DB:", o.read().decode('utf-8', 'replace'))
ssh.close()
