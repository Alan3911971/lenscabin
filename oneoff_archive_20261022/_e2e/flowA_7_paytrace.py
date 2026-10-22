# -*- coding: utf-8 -*-
"""查payment_record按order_id + api.log支付日志"""
import paramiko

ssh = paramiko.SSHClient()
ssh.set_missing_host_key_policy(paramiko.AutoAddPolicy())
ssh.connect('121.229.160.2', port=5366, username='root',
            key_filename=r'C:\Users\Administrator\.ssh\lenscabin_5366_key', timeout=30)

def run(cmd, t=40):
    i, o, e = ssh.exec_command(cmd, timeout=t)
    out = o.read().decode('utf-8', 'replace')
    err = e.read().decode('utf-8', 'replace')
    return out, err

sql = """SELECT id, order_id, out_trade_no, amount, status FROM lc_payment_record WHERE order_id IN (97,103) OR out_trade_no LIKE '%LC17910403212771001%';
SELECT id, order_no, status, pay_time FROM lc_spectacle_order WHERE order_no='LC17910403212771001';
SELECT id, order_no, status, pay_time, transaction_id FROM lc_order WHERE order_no='LC17910403212771001';
"""
sftp = ssh.open_sftp()
with sftp.file('/tmp/q8.sql', 'w') as f:
    f.write(sql)
sftp.close()
out, err = run("mysql -ulenscabin_com -p${DB_PASSWORD:CHANGE_ME_SEE_SERVER} lenscabin_com < /tmp/q8.sql 2>&1")
print("== 订单/支付关联 ==")
print(out)

# api.log 最近支付相关
out, err = run("grep -iE 'notify|pay|wechat|回调|wxpay' /opt/lenscabin/logs/api.log 2>/dev/null | tail -40")
print("== api.log 支付相关(尾部40行) ==")
print(out[-3500:] if out else "(无)")

ssh.close()
