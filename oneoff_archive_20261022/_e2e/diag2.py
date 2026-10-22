# -*- coding: utf-8 -*-
"""查 spectacle订单现状 + admin日志位置 + admin异常"""
import paramiko, io

cli = paramiko.SSHClient()
cli.set_missing_host_key_policy(paramiko.AutoAddPolicy())
cli.connect('121.229.160.2', port=5366, username='root',
            key_filename=r'C:\Users\Administrator\.ssh\lenscabin_5366_key', timeout=30)

def dbq(sql):
    sftp = cli.open_sftp()
    with sftp.file('/tmp/q1.sql','w') as f: f.write(sql)
    sftp.close()
    i,o,e = cli.exec_command("mysql -ulenscabin_com -p${DB_PASSWORD:CHANGE_ME_SEE_SERVER} lenscabin_com < /tmp/q1.sql 2>&1", timeout=30)
    return o.read().decode('utf-8','replace')

cmds = {
    "orders": dbq("SELECT id,order_no,status,store_id FROM lc_spectacle_order ORDER BY id DESC LIMIT 8;\nSELECT id,order_no,status FROM lc_order ORDER BY id DESC LIMIT 8;\n"),
    "admin_logs": "ls -la /opt/lenscabin/logs/ | grep -iE 'admin|saas|callback'; find /opt/lenscabin -name '*.log' -newer /opt/lenscabin/mod-admin.jar 2>/dev/null",
    "admin_err": "grep -rnE 'Exception|ERROR|error' /opt/lenscabin/logs/mod-admin.log | tail -40",
}
out = {}
for k, c in cmds.items():
    i, o, e = cli.exec_command(c, timeout=30)
    out[k] = (o.read().decode('utf-8','replace') + e.read().decode('utf-8','replace')).strip()
cli.close()
with io.open(r"D:\workspace-java\lenscabin-platform\_e2e\diag2.txt", "w", encoding="utf-8") as f:
    for k, v in out.items():
        f.write("===== %s =====\n%s\n\n" % (k, v))
print("done")
