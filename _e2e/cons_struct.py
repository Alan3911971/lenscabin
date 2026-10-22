# -*- coding: utf-8 -*-
"""查 lc_quota_consumption 结构 + 最近流水"""
import paramiko, io

cli = paramiko.SSHClient()
cli.set_missing_host_key_policy(paramiko.AutoAddPolicy())
cli.connect('121.229.160.2', port=5366, username='root',
            key_filename=r'C:\Users\Administrator\.ssh\lenscabin_5366_key', timeout=30)

def dbq(sql):
    sftp = cli.open_sftp()
    with sftp.file('/tmp/q9.sql', 'w') as f:
        f.write(sql)
    sftp.close()
    i, o, e = cli.exec_command("mysql -ulenscabin_com -p${DB_PASSWORD:CHANGE_ME_SEE_SERVER} lenscabin_com < /tmp/q9.sql 2>&1", timeout=30)
    return o.read().decode('utf-8', 'replace')

out = dbq("SHOW COLUMNS FROM lc_quota_consumption;\n"
          "SELECT id,source,quota_type,store_id,remark,created_at FROM lc_quota_consumption ORDER BY id DESC LIMIT 5;\n"
          "SELECT id,device_sn FROM lc_tryon_device WHERE device_sn LIKE 'TC-P0REVIEW%';")
cli.close()
with io.open(r"D:\workspace-java\lenscabin-platform\_e2e\cons_struct.txt", "w", encoding="utf-8") as f:
    f.write(out)
print(out)
