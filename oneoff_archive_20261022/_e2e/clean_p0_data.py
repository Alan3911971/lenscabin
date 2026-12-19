# -*- coding: utf-8 -*-
"""清理复测数据：恢复 balance=644/total_recharged=700/total_consumed=56"""
import paramiko, io, json

cli = paramiko.SSHClient()
cli.set_missing_host_key_policy(paramiko.AutoAddPolicy())
cli.connect('121.229.160.2', port=5366, username='root',
            key_filename=r'C:\Users\Administrator\.ssh\lenscabin_5366_key', timeout=30)

def dbq(sql):
    sftp = cli.open_sftp()
    with sftp.file('/tmp/clean.sql', 'w') as f:
        f.write(sql)
    sftp.close()
    i, o, e = cli.exec_command("mysql -ulenscabin_com -p${DB_PASSWORD:CHANGE_ME_SEE_SERVER} lenscabin_com < /tmp/clean.sql 2>&1", timeout=30)
    return o.read().decode('utf-8', 'replace')

out = {}
# 0) 清理前快照
out["before"] = dbq("SELECT balance,total_recharged,total_consumed FROM lc_store_quota_tryon WHERE store_id=1;\n"
                    "SELECT id,remark FROM lc_store_quota_purchase WHERE id=5;\n"
                    "SELECT id,order_id FROM lc_store_refund WHERE id=18;\n"
                    "SELECT id,result_image FROM tryon_record WHERE id=97;\n"
                    "SELECT id FROM tryon_device WHERE device_sn LIKE 'TC-P0REVIEW%';\n"
                    "SELECT id,source,quota_type FROM store_quota_consumption WHERE tryon_record_id=97;")

# 1) 删除测试数据
out["delete"] = dbq("DELETE FROM lc_store_quota_purchase WHERE id=5 AND remark LIKE '微信支付订单号：LC1791112829162';\n"
                    "DELETE FROM lc_store_refund WHERE id=18;\n"
                    "DELETE FROM tryon_record WHERE id=97;\n"
                    "DELETE FROM store_quota_consumption WHERE tryon_record_id=97;\n"
                    "DELETE FROM tryon_device WHERE device_sn LIKE 'TC-P0REVIEW%';")

# 2) 余额修正：撤销充值(-1, total_recharged-1) + 回补试戴(+1, total_consumed-1) -> 净 644/700/56
out["fix"] = dbq("UPDATE lc_store_quota_tryon SET balance=balance-1, total_recharged=total_recharged-1 WHERE store_id=1;\n"
                 "UPDATE lc_store_quota_tryon SET balance=balance+1, total_consumed=total_consumed-1 WHERE store_id=1;\n"
                 "SELECT balance,total_recharged,total_consumed FROM lc_store_quota_tryon WHERE store_id=1;")

cli.close()
with io.open(r"D:\workspace-java\lenscabin-platform\_e2e\clean_result.json", "w", encoding="utf-8") as f:
    json.dump(out, f, ensure_ascii=False, indent=2)
print(json.dumps(out, ensure_ascii=False, indent=2))
