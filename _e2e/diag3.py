# -*- coding: utf-8 -*-
"""查订单现状 + admin运行日志异常"""
import paramiko, io

cli = paramiko.SSHClient()
cli.set_missing_host_key_policy(paramiko.AutoAddPolicy())
cli.connect('121.229.160.2', port=5366, username='root',
            key_filename=r'C:\Users\Administrator\.ssh\lenscabin_5366_key', timeout=30)

def dbq(sql):
    sftp = cli.open_sftp()
    with sftp.file('/tmp/q2.sql', 'w') as f:
        f.write(sql)
    sftp.close()
    i, o, e = cli.exec_command("mysql -ulenscabin_com -p${DB_PASSWORD:CHANGE_ME_SEE_SERVER} lenscabin_com < /tmp/q2.sql 2>&1", timeout=30)
    return o.read().decode('utf-8', 'replace')

r1 = dbq("SELECT id,order_no,status,store_id FROM lc_spectacle_order ORDER BY id DESC LIMIT 8;\n"
         "SELECT id,order_no,status FROM lc_order ORDER BY id DESC LIMIT 8;")
i, o, e = cli.exec_command("grep -nE 'Exception|ERROR|LC|callback' /opt/lenscabin/logs/lenscabin-admin/spring.log | tail -40", timeout=30)
r2 = o.read().decode('utf-8', 'replace')

with io.open(r'D:\workspace-java\lenscabin-platform\_e2e\diag3.txt', 'w', encoding='utf-8') as f:
    f.write('===== orders =====\n' + r1 + '\n===== admin spring.log err =====\n' + r2)
cli.close()
print('done')
