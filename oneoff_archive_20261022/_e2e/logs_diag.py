# -*- coding: utf-8 -*-
"""查 admin(充值回调500) 与 merchant(退款) 日志"""
import paramiko, io

cli = paramiko.SSHClient()
cli.set_missing_host_key_policy(paramiko.AutoAddPolicy())
cli.connect('121.229.160.2', port=5366, username='root',
            key_filename=r'C:\Users\Administrator\.ssh\lenscabin_5366_key', timeout=30)

cmds = {
    "admin_cb": "grep -nE 'ERROR|Exception|LC订单|callback' /opt/lenscabin/logs/mod-admin.log | tail -30",
    "merchant_refund": "grep -nE 'Refund|refund|退款' /opt/lenscabin/logs/lenscabin-merchant/spring.log | tail -25",
}
out = {}
for k, c in cmds.items():
    i, o, e = cli.exec_command(c, timeout=30)
    out[k] = (o.read().decode("utf-8","replace") + e.read().decode("utf-8","replace")).strip()
cli.close()
with io.open(r"D:\workspace-java\lenscabin-platform\_e2e\logs_diag.txt", "w", encoding="utf-8") as f:
    for k, v in out.items():
        f.write("===== %s =====\n%s\n\n" % (k, v))
print("done")
