# -*- coding: utf-8 -*-
"""P0 部署后线上复测：试戴单次扣费 / 充值回调到账 / 退款确认收货"""
import sys, os, json, time, base64, urllib.request, urllib.error, paramiko, io, subprocess, datetime

BASE = r"D:\workspace-java\lenscabin-platform\_e2e"
LOG = os.path.join(BASE, "recheck_p0_result.json")
RESULT = {}

HOST = "121.229.160.2"; PORT = 5366; USER = "root"
KEY = r"C:\Users\Administrator\.ssh\lenscabin_5366_key"
DB_USER = "lenscabin_com"; DB_PASS = "${DB_PASSWORD:CHANGE_ME_SEE_SERVER}"; DB = "lenscabin_com"
TS = str(int(time.time() * 1000))[-13:]

cli = paramiko.SSHClient()
cli.set_missing_host_key_policy(paramiko.AutoAddPolicy())
cli.connect(HOST, port=PORT, username=USER, key_filename=KEY, timeout=30)

def dbq(sql):
    sftp = cli.open_sftp()
    with sftp.file("/tmp/recheck.sql", "w") as f:
        f.write(sql)
    sftp.close()
    i, o, e = cli.exec_command("mysql -u%s -p%s %s < /tmp/recheck.sql 2>&1" % (DB_USER, DB_PASS, DB), timeout=60)
    return o.read().decode("utf-8", "replace").strip()

def http(method, url, body=None, timeout=60, cookie=None, form=None):
    data = None
    headers = {}
    if form is not None:
        data = urllib.parse.urlencode(form).encode()
        headers["Content-Type"] = "application/x-www-form-urlencoded"
    elif body is not None:
        data = json.dumps(body).encode()
        headers["Content-Type"] = "application/json"
    if cookie: headers["Cookie"] = cookie
    req = urllib.request.Request(url, data=data, method=method, headers=headers)
    try:
        with urllib.request.urlopen(req, timeout=timeout) as r:
            return r.status, r.geturl(), r.read().decode("utf-8", "replace"), dict(r.headers)
    except urllib.error.HTTPError as e:
        return e.code, e.geturl(), e.read().decode("utf-8", "replace"), dict(e.headers)
    except Exception as e:
        return 0, "", str(e), {}

try:
    # ============ 快照 ============
    snap = dbq("SELECT id,balance,total_recharged,total_consumed FROM lc_store_quota_tryon WHERE store_id=1;\n"
               "SELECT COUNT(*) AS c FROM lc_quota_consumption;\n"
               "SELECT id,status FROM lc_spectacle_order WHERE id=103;\n"
               "SELECT COUNT(*) AS c FROM lc_store_refund;\n"
               "SELECT COUNT(*) AS c FROM lc_store_quota_purchase;")
    RESULT["snapshot"] = snap

    # ============ P0-2 试戴 ============
    try:
        req = urllib.request.Request("https://aka.doubaocdn.com/s/NiTfJp6qmt", headers={"User-Agent": "Mozilla/5.0"})
        img = urllib.request.urlopen(req, timeout=60).read()
        b64 = base64.b64encode(img).decode()
        photo = "data:image/jpeg;base64," + b64
        devsn = "TC-P0REVIEW-" + TS
        st, url, body, hd = http("POST", "https://lenscabin.com/api/v1/device/tryon",
                                 {"deviceSn": devsn, "frameId": 1, "frameName": "黑金系列复古圆框眼镜",
                                  "userPhoto": photo, "customerId": 32, "faceData": "p0-review"}, timeout=240)
        RESULT["tryon"] = {"status": st, "resp": body[:800]}
        # 查扣费流水与余额
        q = dbq("SELECT source,quota_type,tryon_count,created_at FROM lc_quota_consumption ORDER BY id DESC LIMIT 4;\n"
                "SELECT balance,total_consumed FROM lc_store_quota_tryon WHERE store_id=1;")
        RESULT["tryon_db"] = q
    except Exception as e:
        RESULT["tryon"] = {"error": str(e)}

    # ============ P0-1 充值回调 ============
    try:
        orderNo = "LC" + TS
        ins = dbq("INSERT INTO lc_store_quota_purchase (store_id,factory_id,quota_type,tryon_amount,model_amount,unit_price,total_amount,payment_status,payment_method,remark,created_at,updated_at) "
                  "VALUES (1,1,'TRYON',1,0,1.00,1.00,'PENDING','WECHAT','微信支付订单号：%s',NOW(),NOW());\n"
                  "SELECT LAST_INSERT_ID() AS id;\n" % orderNo)
        RESULT["recharge_insert"] = ins.strip().splitlines()[-1] if ins else ""
        st, url, body, hd = http("POST", "https://saas.lenscabin.com/api/wechat-pay/mock-callback?outTradeNo=" + orderNo, timeout=60)
        RESULT["recharge_callback"] = {"status": st, "resp": body[:500]}
        q = dbq("SELECT id,payment_status,confirmed_at,confirmed_by,remark FROM lc_store_quota_purchase WHERE remark LIKE '%%%s';\n"
                "SELECT balance,total_recharged,total_consumed FROM lc_store_quota_tryon WHERE store_id=1;\n" % orderNo)
        RESULT["recharge_db"] = q
        st2, url2, body2, hd2 = http("GET", "https://sj.lenscabin.com/merchant/wechat-pay/query-order/" + orderNo, timeout=60)
        RESULT["recharge_query"] = {"status": st2, "resp": body2[:400]}
    except Exception as e:
        RESULT["recharge"] = {"error": str(e)}

    # ============ P0-3 退款确认收货 ============
    try:
        # 用订单103建一笔 RETURN_SHIPPED 退款单
        ins = dbq("INSERT INTO lc_store_refund (store_id,order_id,order_source,refund_type,after_sale_type,reason,refund_amount,status,customer_name,customer_phone,platform,created_at,updated_at) "
                  "VALUES (1,103,'SPECTACLE','RETURN','RETURN','P0复测：确认收货链路','0.01','RETURN_SHIPPED','alan','13851918986','WECHAT',NOW(),NOW());\n"
                  "SELECT LAST_INSERT_ID() AS id;\n")
        rid = ins.strip().splitlines()[-1]
        RESULT["refund_insert_id"] = rid
        # 后台登录拿 session
        st, url, body, hd = http("POST", "https://sj.lenscabin.com/merchant/login",
                                 form={"username": "sjdz", "password": "admin321", "factoryId": "1"}, timeout=60)
        cookie = hd.get("Set-Cookie", "").split(";")[0]
        RESULT["refund_login"] = {"status": st, "cookie": bool(cookie), "loc": url}
        # 确认收货
        st, url, body, hd = http("POST", "https://sj.lenscabin.com/merchant/refunds/receive/" + str(rid), timeout=60, cookie=cookie)
        RESULT["refund_receive"] = {"status": st, "loc": url, "body": body[:400]}
        q = dbq("SELECT id,status,refund_transaction_id,return_received_at,handled_by FROM lc_store_refund WHERE id=%s;\n"
                "SELECT id,status FROM lc_spectacle_order WHERE id=103;\n" % rid)
        RESULT["refund_db"] = q
    except Exception as e:
        RESULT["refund"] = {"error": str(e)}

finally:
    cli.close()

with io.open(LOG, "w", encoding="utf-8") as f:
    json.dump(RESULT, f, ensure_ascii=False, indent=2)
print("DONE ->", LOG)
