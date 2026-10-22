# -*- coding: utf-8 -*-
"""P0-3 补测：退款单指向存在的订单102 -> receive 观察行为"""
import paramiko, io, urllib.request, urllib.error, urllib.parse, http.cookiejar, json

cli = paramiko.SSHClient()
cli.set_missing_host_key_policy(paramiko.AutoAddPolicy())
cli.connect('121.229.160.2', port=5366, username='root',
            key_filename=r'C:\Users\Administrator\.ssh\lenscabin_5366_key', timeout=30)

def dbq(sql):
    sftp = cli.open_sftp()
    with sftp.file('/tmp/q4.sql', 'w') as f:
        f.write(sql)
    sftp.close()
    i, o, e = cli.exec_command("mysql -ulenscabin_com -p${DB_PASSWORD:CHANGE_ME_SEE_SERVER} lenscabin_com < /tmp/q4.sql 2>&1", timeout=30)
    return o.read().decode('utf-8', 'replace')

out = {}
# 退款单18 改指向订单102
out["update"] = dbq("UPDATE lc_store_refund SET order_id=102, order_source='SPECTACLE' WHERE id=18;\nSELECT id,order_id,status FROM lc_store_refund WHERE id=18;")

# 登录 + receive
cj = http.cookiejar.CookieJar()
opener = urllib.request.build_opener(urllib.request.HTTPCookieProcessor(cj))
data = urllib.parse.urlencode({"username": "sjdz", "password": "admin321", "factoryId": "1"}).encode()
req = urllib.request.Request("https://sj.lenscabin.com/merchant/login", data=data, method="POST")
resp = opener.open(req, timeout=60)
out["login"] = resp.geturl()
try:
    req2 = urllib.request.Request("https://sj.lenscabin.com/merchant/refunds/receive/18", method="POST")
    resp2 = opener.open(req2, timeout=60)
    out["receive"] = {"status": resp2.status, "final": resp2.geturl()}
except urllib.error.HTTPError as e:
    out["receive"] = {"status": e.code, "body": e.read().decode()[:300]}

# 查结果 + 订单102状态
out["db"] = dbq("SELECT id,order_id,status,refund_transaction_id,return_received_at FROM lc_store_refund WHERE id=18;\n"
                "SELECT id,order_no,status FROM lc_spectacle_order WHERE id=102;")

# merchant 日志
i, o, e = cli.exec_command("grep -E 'Refund' /opt/lenscabin/logs/lenscabin-merchant/spring.log | tail -6", timeout=30)
out["merchant_log"] = o.read().decode('utf-8','replace').strip()

cli.close()
with io.open(r"D:\workspace-java\lenscabin-platform\_e2e\recheck_refund2.json", "w", encoding="utf-8") as f:
    json.dump(out, f, ensure_ascii=False, indent=2)
print(json.dumps(out, ensure_ascii=False, indent=2))
