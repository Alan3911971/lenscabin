# -*- coding: utf-8 -*-
"""验证下单后双表落库（带stderr诊断）"""
import paramiko, sys
ssh = paramiko.SSHClient()
ssh.set_missing_host_key_policy(paramiko.AutoAddPolicy())
ssh.connect('121.229.160.2', port=5366, username='root',
            key_filename=r'C:\Users\Administrator\.ssh\lenscabin_5366_key', timeout=30)

sql = r"""
SELECT 'spectacle' src, id, order_no, customer_id, status, total_amount, payment_status FROM lc_spectacle_order WHERE order_no='LC17910403212771001'
UNION ALL
SELECT 'order', id, order_no, user_id, status, total_amount, payment_status FROM lc_order WHERE order_no='LC17910403212771001';
"""
i, o, e = ssh.exec_command("mysql -ulenscabin_com -p${DB_PASSWORD:CHANGE_ME_SEE_SERVER} lenscabin_com -e \"" + sql + "\"", timeout=30)
print("STDOUT:")
print(o.read().decode('utf-8', 'replace'))
print("STDERR:", e.read().decode('utf-8', 'replace')[:500])

i2, o2, e2 = ssh.exec_command("mysql -ulenscabin_com -p${DB_PASSWORD:CHANGE_ME_SEE_SERVER} lenscabin_com -e \"SHOW TABLES LIKE 'lc_%order%';\"", timeout=30)
print("ORDER TABLES:")
print(o2.read().decode('utf-8', 'replace'))
ssh.close()
