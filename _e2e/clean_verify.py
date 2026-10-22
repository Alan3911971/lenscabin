# -*- coding: utf-8 -*-
"""补删剩余测试数据并最终验证"""
import paramiko, io, json

cli = paramiko.SSHClient()
cli.set_missing_host_key_policy(paramiko.AutoAddPolicy())
cli.connect('121.229.160.2', port=5366, username='root',
            key_filename=r'C:\Users\Administrator\.ssh\lenscabin_5366_key', timeout=30)

def dbq(sql):
    sftp = cli.open_sftp()
    with sftp.file('/tmp/q8.sql', 'w') as f:
        f.write(sql)
    sftp.close()
    i, o, e = cli.exec_command("mysql -ulenscabin_com -p${DB_PASSWORD:CHANGE_ME_SEE_SERVER} lenscabin_com < /tmp/q8.sql 2>&1", timeout=30)
    return o.read().decode('utf-8', 'replace')

out = {}
out["leftover"] = dbq("SELECT id,source,quota_type,tryon_record_id FROM lc_quota_consumption WHERE tryon_record_id=97;\n"
                      "SELECT id,device_sn FROM lc_tryon_device WHERE device_sn LIKE 'TC-P0REVIEW%';\n"
                      "SELECT COUNT(*) c FROM lc_tryon_record WHERE id=97;")
out["delete"] = dbq("DELETE FROM lc_quota_consumption WHERE tryon_record_id=97;\n"
                    "DELETE FROM lc_tryon_device WHERE device_sn LIKE 'TC-P0REVIEW%';")
out["final"] = dbq("SELECT COUNT(*) c FROM lc_quota_consumption WHERE tryon_record_id=97;\n"
                   "SELECT COUNT(*) c FROM lc_tryon_device WHERE device_sn LIKE 'TC-P0REVIEW%';\n"
                   "SELECT COUNT(*) c FROM lc_tryon_record WHERE id=97;\n"
                   "SELECT COUNT(*) c FROM lc_store_quota_purchase WHERE id=5;\n"
                   "SELECT COUNT(*) c FROM lc_store_refund WHERE id=18;\n"
                   "SELECT balance,total_recharged,total_consumed FROM lc_store_quota_tryon WHERE store_id=1;\n"
                   "SELECT COUNT(*) c FROM lc_quota_consumption;")
cli.close()
with io.open(r"D:\workspace-java\lenscabin-platform\_e2e\clean_verify.json", "w", encoding="utf-8") as f:
    json.dump(out, f, ensure_ascii=False, indent=2)
print(json.dumps(out, ensure_ascii=False, indent=2))
