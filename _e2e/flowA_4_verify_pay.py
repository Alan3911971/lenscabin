# -*- coding: utf-8 -*-
"""验证支付结果：API订单状态 + 数据库三表"""
import sys, time, json
sys.path.insert(0, r'D:\workspace-java\lenscabin-platform\_e2e')
from api_client import call
import paramiko

TOKEN = "site_32_%d" % int(time.time()*1000)

print("== API: C端订单列表(最新) ==")
st, od = call('GET', '/api/v1/orders/list?page=1&limit=3', token=TOKEN)
if od.get('orders'):
    o = od['orders'][0]
    print("最新订单:", json.dumps({k: o.get(k) for k in ('id','orderNo','status','totalAmount','paymentMethod')}, ensure_ascii=False))
else:
    print(json.dumps(od, ensure_ascii=False)[:300])

print("== API: 后台订单列表(找LC17910403212771001) ==")
st, mo = call('GET', '/api/v1/merchant/orders?page=1&size=10&keyword=LC17910403212771001')
print(json.dumps(mo, ensure_ascii=False)[:600])

sql = """SELECT 'spectacle' src, id, order_no, member_id, status, total_amount, payment_status
FROM lc_spectacle_order WHERE order_no='LC17910403212771001'
UNION ALL
SELECT 'order', id, order_no, user_id, status, total_amount, payment_status
FROM lc_order WHERE order_no='LC17910403212771001';
SELECT id, order_no, total_fee, pay_status, channel, transaction_id, created_at
FROM lc_payment_record WHERE order_no LIKE '%LC17910403212771001%';
"""
ssh = paramiko.SSHClient()
ssh.set_missing_host_key_policy(paramiko.AutoAddPolicy())
ssh.connect('121.229.160.2', port=5366, username='root',
            key_filename=r'C:\Users\Administrator\.ssh\lenscabin_5366_key', timeout=30)
sftp = ssh.open_sftp()
with sftp.file('/tmp/q3.sql', 'w') as f:
    f.write(sql)
sftp.close()
i, o, e = ssh.exec_command("mysql -ulenscabin_com -p${DB_PASSWORD:CHANGE_ME_SEE_SERVER} lenscabin_com < /tmp/q3.sql 2>&1", timeout=30)
print("== DB ==")
print(o.read().decode('utf-8', 'replace'))
ssh.close()
