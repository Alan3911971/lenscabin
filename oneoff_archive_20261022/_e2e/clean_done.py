# -*- coding: utf-8 -*-
"""最终补删 + 全面验证清理"""
import paramiko, io, json

cli = paramiko.SSHClient()
cli.set_missing_host_key_policy(paramiko.AutoAddPolicy())
cli.connect('121.229.160.2', port=5366, username='root',
            key_filename=r'C:\Users\Administrator\.ssh\lenscabin_5366_key', timeout=30)

def dbq(sql):
    sftp = cli.open_sftp()
    with sftp.file('/tmp/q10.sql', 'w') as f:
        f.write(sql)
    sftp.close()
    i, o, e = cli.exec_command("mysql -ulenscabin_com -p${DB_PASSWORD:CHANGE_ME_SEE_SERVER} lenscabin_com < /tmp/q10.sql 2>&1", timeout=30)
    return o.read().decode('utf-8', 'replace')

out = {}
out["delete"] = dbq("DELETE FROM lc_quota_consumption WHERE id=102 AND source='STORE_TRYON';\n"
                    "DELETE FROM lc_tryon_device WHERE device_sn LIKE 'TC-P0REVIEW%';\n"
                    "DELETE FROM lc_tryon_record WHERE id=97;")
out["verify"] = dbq("SELECT COUNT(*) c FROM lc_quota_consumption WHERE id=102;\n"
                    "SELECT COUNT(*) c FROM lc_tryon_device WHERE device_sn LIKE 'TC-P0REVIEW%';\n"
                    "SELECT COUNT(*) c FROM lc_tryon_record WHERE id=97;\n"
                    "SELECT COUNT(*) c FROM lc_store_quota_purchase WHERE id=5;\n"
                    "SELECT COUNT(*) c FROM lc_store_refund WHERE id=18;\n"
                    "SELECT balance,total_recharged,total_consumed FROM lc_store_quota_tryon WHERE store_id=1;\n"
                    "SELECT COUNT(*) c FROM lc_quota_consumption;\n"
                    "SELECT COUNT(*) c FROM lc_tryon_record;\n"
                    "SELECT id,order_no,status FROM lc_spectacle_order WHERE id IN (102,103);")
cli.close()
with io.open(r"D:\workspace-java\lenscabin-platform\_e2e\clean_done.json", "w", encoding="utf-8") as f:
    json.dump(out, f, ensure_ascii=False, indent=2)
print(json.dumps(out, ensure_ascii=False, indent=2))
