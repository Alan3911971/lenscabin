# -*- coding: utf-8 -*-
"""P0-1 重测：外网 mock-callback 充值到账"""
import paramiko, io, urllib.request, urllib.error, json, time

cli = paramiko.SSHClient()
cli.set_missing_host_key_policy(paramiko.AutoAddPolicy())
cli.connect('121.229.160.2', port=5366, username='root',
            key_filename=r'C:\Users\Administrator\.ssh\lenscabin_5366_key', timeout=30)

def dbq(sql):
    sftp = cli.open_sftp()
    with sftp.file('/tmp/q3.sql', 'w') as f:
        f.write(sql)
    sftp.close()
    i, o, e = cli.exec_command("mysql -ulenscabin_com -p${DB_PASSWORD:CHANGE_ME_SEE_SERVER} lenscabin_com < /tmp/q3.sql 2>&1", timeout=30)
    return o.read().decode('utf-8', 'replace')

out = {}
# 拿 LC 单
q = dbq("SELECT id,remark,payment_status FROM lc_store_quota_purchase ORDER BY id DESC LIMIT 3;\n"
        "SELECT balance,total_recharged FROM lc_store_quota_tryon WHERE store_id=1;")
out["before"] = q
remark = [l for l in q.splitlines() if "微信支付订单号" in l]
orderNo = None
if remark:
    orderNo = remark[0].split("微信支付订单号：")[-1].split("\t")[0].strip()
out["orderNo"] = orderNo

if orderNo:
    try:
        req = urllib.request.Request("https://saas.lenscabin.com/api/wechat-pay/mock-callback?outTradeNo=" + orderNo, method="POST")
        with urllib.request.urlopen(req, timeout=60) as r:
            out["callback"] = {"status": r.status, "resp": r.read().decode()[:300]}
    except urllib.error.HTTPError as e:
        out["callback"] = {"status": e.code, "resp": e.read().decode()[:300]}
    except Exception as e:
        out["callback"] = {"error": str(e)}
    time.sleep(2)
    q2 = dbq("SELECT id,payment_status,confirmed_at,confirmed_by FROM lc_store_quota_purchase WHERE remark LIKE '%" + orderNo + "';\n"
             "SELECT balance,total_recharged,total_consumed FROM lc_store_quota_tryon WHERE store_id=1;\n")
    out["after"] = q2
    # query-order
    try:
        req2 = urllib.request.Request("https://sj.lenscabin.com/merchant/wechat-pay/query-order/" + orderNo, method="GET")
        with urllib.request.urlopen(req2, timeout=60) as r:
            out["query"] = {"status": r.status, "resp": r.read().decode()[:300]}
    except Exception as e:
        out["query"] = {"error": str(e)}

cli.close()
with io.open(r"D:\workspace-java\lenscabin-platform\_e2e\recheck_recharge.json", "w", encoding="utf-8") as f:
    json.dump(out, f, ensure_ascii=False, indent=2)
print(json.dumps(out, ensure_ascii=False, indent=2))
