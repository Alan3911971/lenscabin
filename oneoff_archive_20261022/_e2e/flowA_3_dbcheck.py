# -*- coding: utf-8 -*-
"""验证下单后双表落库与状态一致性（订单LC17910403212771001）"""
import paramiko
ssh = paramiko.SSHClient()
ssh.set_missing_host_key_policy(paramiko.AutoAddPolicy())
ssh.connect('121.229.160.2', port=5366, username='root',
            key_filename=r'C:\Users\Administrator\.ssh\lenscabin_5366_key', timeout=30)

queries = [
    ("lc_spectacle_order", "SELECT id, order_no, customer_id, status, total_amount, payment_status FROM lc_spectacle_order WHERE order_no='LC17910403212771001';"),
    ("lc_order", "SELECT id, order_no, user_id, status, total_amount, payment_status FROM lc_order WHERE order_no='LC17910403212771001';"),
    ("lc_payment_record", "SELECT id, order_no, total_fee, pay_status, channel FROM lc_payment_record WHERE order_no LIKE '%LC17910403212771001%';"),
]
for name, q in queries:
    i, o, e = ssh.exec_command("mysql -ulenscabin_com -p${DB_PASSWORD:CHANGE_ME_SEE_SERVER} lenscabin_com -e \"%s\" 2>/dev/null" % q, timeout=30)
    out = o.read().decode('utf-8', 'replace').strip()
    print("== %s ==" % name)
    print(out if out else "(无记录)")
    print()
ssh.close()
