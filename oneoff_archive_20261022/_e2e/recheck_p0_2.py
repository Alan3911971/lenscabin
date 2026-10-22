# -*- coding: utf-8 -*-
"""复测补跑：P0-1 充值回调（修正SQL） + P0-3 退款确认收货（cookiejar会话）"""
import sys, os, json, time, urllib.request, urllib.error, urllib.parse, http.cookiejar, paramiko, io

BASE = r"D:\workspace-java\lenscabin-platform\_e2e"
LOG = os.path.join(BASE, "recheck_p0_result2.json")
RESULT = {}
TS = str(int(time.time() * 1000))[-13:]

cli = paramiko.SSHClient()
cli.set_missing_host_key_policy(paramiko.AutoAddPolicy())
cli.connect('121.229.160.2', port=5366, username='root',
            key_filename=r'C:\Users\Administrator\.ssh\lenscabin_5366_key', timeout=30)

def dbq(sql):
    sftp = cli.open_sftp()
    with sftp.file("/tmp/recheck2.sql", "w") as f:
        f.write(sql)
    sftp.close()
    i, o, e = cli.exec_command("mysql -ulenscabin_com -p${DB_PASSWORD:CHANGE_ME_SEE_SERVER} lenscabin_com < /tmp/recheck2.sql 2>&1", timeout=60)
    return o.read().decode("utf-8", "replace").strip()

# ============ P0-1 充值 ============
try:
    orderNo = "LC" + TS
    ins = dbq("INSERT INTO lc_store_quota_purchase (store_id,factory_id,quota_type,tryon_amount,model_amount,unit_price,total_amount,payment_status,payment_method,remark,created_at) "
              "VALUES (1,1,'TRYON',1,0,1.00,1.00,'PENDING','WECHAT','微信支付订单号：%s',NOW());\n"
              "SELECT id FROM lc_store_quota_purchase WHERE remark LIKE '%%%s';\n" % (orderNo, orderNo))
    RESULT["recharge_insert"] = ins
    req = urllib.request.Request("https://saas.lenscabin.com/api/wechat-pay/mock-callback?outTradeNo=" + orderNo, method="POST")
    with urllib.request.urlopen(req, timeout=60) as r:
        RESULT["recharge_callback"] = {"status": r.status, "resp": r.read().decode()[:400]}
    q = dbq("SELECT id,payment_status,confirmed_at,confirmed_by FROM lc_store_quota_purchase WHERE remark LIKE '%%%s';\n"
            "SELECT balance,total_recharged FROM lc_store_quota_tryon WHERE store_id=1;\n" % orderNo)
    RESULT["recharge_db"] = q
    req2 = urllib.request.Request("https://sj.lenscabin.com/merchant/wechat-pay/query-order/" + orderNo, method="GET")
    with urllib.request.urlopen(req2, timeout=60) as r:
        RESULT["recharge_query"] = {"status": r.status, "resp": r.read().decode()[:300]}
except Exception as e:
    RESULT["recharge"] = {"error": str(e)}

# ============ P0-3 退款确认收货（退款单18已建） ============
try:
    cj = http.cookiejar.CookieJar()
    opener = urllib.request.build_opener(urllib.request.HTTPCookieProcessor(cj))
    data = urllib.parse.urlencode({"username": "sjdz", "password": "admin321", "factoryId": "1"}).encode()
    req = urllib.request.Request("https://sj.lenscabin.com/merchant/login", data=data, method="POST")
    resp = opener.open(req, timeout=60)
    RESULT["refund_login"] = {"status": resp.status, "final": resp.geturl(), "cookies": [c.name for c in cj]}
    req2 = urllib.request.Request("https://sj.lenscabin.com/merchant/refunds/receive/18", method="POST")
    resp2 = opener.open(req2, timeout=60)
    RESULT["refund_receive"] = {"status": resp2.status, "final": resp2.geturl()}
    q = dbq("SELECT id,status,refund_transaction_id,return_received_at,handled_by FROM lc_store_refund WHERE id=18;\n"
            "SELECT id,status FROM lc_spectacle_order WHERE id=103;")
    RESULT["refund_db"] = q
except urllib.error.HTTPError as e:
    RESULT["refund"] = {"error": "HTTP " + str(e.code) + " " + e.read().decode()[:200]}
except Exception as e:
    RESULT["refund"] = {"error": str(e)}

cli.close()
with io.open(LOG, "w", encoding="utf-8") as f:
    json.dump(RESULT, f, ensure_ascii=False, indent=2)
print("DONE")
