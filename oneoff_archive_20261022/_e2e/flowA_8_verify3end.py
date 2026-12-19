# -*- coding: utf-8 -*-
"""支付成功后验证三端状态联动"""
import sys, time, json
sys.path.insert(0, r'D:\workspace-java\lenscabin-platform\_e2e')
from api_client import call
import paramiko

TOKEN = "site_32_%d" % int(time.time()*1000)

print("== 1. C端API订单状态 ==")
st, od = call('GET', '/api/v1/orders/list?page=1&limit=3', token=TOKEN)
if od.get('orders'):
    o = od['orders'][0]
    print(json.dumps({k: o.get(k) for k in ('id','orderNo','status','totalAmount','payTime')}, ensure_ascii=False))
else:
    print(json.dumps(od, ensure_ascii=False)[:300])

print("== 2. 后台API订单状态 ==")
st, mo = call('GET', '/api/v1/merchant/orders?page=1&size=5&keyword=LC17910403212771001')
s = json.dumps(mo, ensure_ascii=False)
print(s[:800])

sql = """SELECT 'spectacle' src, id, order_no, status, pay_time, total_amount FROM lc_spectacle_order WHERE order_no='LC17910403212771001';
SELECT 'order' src, id, order_no, status, pay_time, total_amount, transaction_id FROM lc_order WHERE order_no='LC17910403212771001';
"""
ssh = paramiko.SSHClient()
ssh.set_missing_host_key_policy(paramiko.AutoAddPolicy())
ssh.connect('121.229.160.2', port=5366, username='root',
            key_filename=r'C:\Users\Administrator\.ssh\lenscabin_5366_key', timeout=30)
sftp = ssh.open_sftp()
with sftp.file('/tmp/q9.sql', 'w') as f:
    f.write(sql)
sftp.close()
i, o, e = ssh.exec_command("mysql -ulenscabin_com -p${DB_PASSWORD:CHANGE_ME_SEE_SERVER} lenscabin_com < /tmp/q9.sql 2>&1", timeout=30)
print("== 3. 数据库双表 ==")
print(o.read().decode('utf-8', 'replace'))
ssh.close()
