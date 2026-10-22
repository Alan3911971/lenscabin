# -*- coding: utf-8 -*-
"""查订单103金额与支付配置"""
import paramiko
sql = """SELECT id, order_no, total_amount, frame_price, status, site_id, store_id FROM lc_spectacle_order WHERE id=103;
SELECT id, site_id, wx_mchid, wx_cert_path, wx_app_id FROM lc_site_pay_config;
SELECT id, order_id, out_trade_no, platform, amount, status FROM lc_payment_record WHERE order_id=103;
"""
ssh = paramiko.SSHClient()
ssh.set_missing_host_key_policy(paramiko.AutoAddPolicy())
ssh.connect('121.229.160.2', port=5366, username='root',
            key_filename=r'C:\Users\Administrator\.ssh\lenscabin_5366_key', timeout=30)
sftp = ssh.open_sftp()
with sftp.file('/tmp/qd3.sql', 'w') as f:
    f.write(sql)
sftp.close()
i, o, e = ssh.exec_command("mysql -ulenscabin_com -p${DB_PASSWORD:CHANGE_ME_SEE_SERVER} lenscabin_com < /tmp/qd3.sql 2>&1", timeout=30)
print(o.read().decode('utf-8', 'replace'))
ssh.close()
