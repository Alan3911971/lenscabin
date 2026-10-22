# -*- coding: utf-8 -*-
"""查tryon相关表名 + 确认剩余测试数据"""
import paramiko, io

cli = paramiko.SSHClient()
cli.set_missing_host_key_policy(paramiko.AutoAddPolicy())
cli.connect('121.229.160.2', port=5366, username='root',
            key_filename=r'C:\Users\Administrator\.ssh\lenscabin_5366_key', timeout=30)

def dbq(sql):
    sftp = cli.open_sftp()
    with sftp.file('/tmp/q5.sql', 'w') as f:
        f.write(sql)
    sftp.close()
    i, o, e = cli.exec_command("mysql -ulenscabin_com -p${DB_PASSWORD:CHANGE_ME_SEE_SERVER} lenscabin_com < /tmp/q5.sql 2>&1", timeout=30)
    return o.read().decode('utf-8', 'replace')

out = {}
out["tables"] = dbq("SHOW TABLES LIKE '%tryon%';\nSHOW TABLES LIKE '%record%';\nSHOW TABLES LIKE '%device%';")
out["leftover"] = dbq("SELECT id,device_sn FROM tryon_device WHERE device_sn LIKE 'TC-P0REVIEW%';\n"
                      "SELECT id,tryon_record_id,source FROM store_quota_consumption WHERE tryon_record_id=97;\n"
                      "SELECT COUNT(*) c FROM lc_store_quota_purchase WHERE id=5;\n"
                      "SELECT COUNT(*) c FROM lc_store_refund WHERE id=18;\n"
                      "SELECT balance,total_recharged,total_consumed FROM lc_store_quota_tryon WHERE store_id=1;")
cli.close()
with io.open(r"D:\workspace-java\lenscabin-platform\_e2e\clean_check.txt", "w", encoding="utf-8") as f:
    f.write("===== tables =====\n%s\n===== leftover =====\n%s\n" % (out["tables"], out["leftover"]))
print(out["tables"])
print(out["leftover"])
