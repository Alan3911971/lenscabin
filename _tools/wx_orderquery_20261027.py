#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
微信支付 v2 orderquery 批量查单。
用途：判定 lc_store_quota_purchase 里 PENDING 的历史订单，到底是「付了钱回调没进业务」还是「压根没付」。
密钥从生产库 lc_wechat_pay_config 现读，不落盘、不打印。
"""
import hashlib
import random
import string
import subprocess
import sys
import time
import urllib.request
import xml.etree.ElementTree as ET

MYSQL = "mysql -ulenscabin_com -p{PW} lenscabin_com -N -B -e \"{SQL}\""


def sh(cmd):
    return subprocess.check_output(cmd, shell=True, stderr=subprocess.DEVNULL).decode("utf-8", "ignore")


def mysql_one(sql):
    pw = sh('head -1 /root/mysql_pw_20261022.txt | sed "s/.*: //"').strip()
    out = sh(MYSQL.format(PW=pw, SQL=sql)).strip()
    return out


def load_cfg():
    row = mysql_one("SELECT mch_id, app_id, apiv2key FROM lc_wechat_pay_config WHERE enabled=1 LIMIT 1;")
    mch, appid, key = row.split("\t")[:3]
    return mch.strip(), appid.strip(), key.strip()


def sign(params, key):
    items = [(k, v) for k, v in params.items() if k != "sign" and v not in (None, "")]
    items.sort()
    raw = "&".join("%s=%s" % (k, v) for k, v in items) + "&key=" + key
    return hashlib.md5(raw.encode("utf-8")).hexdigest().upper()


def to_xml(params):
    body = "".join("<%s>%s</%s>" % (k, v, k) for k, v in params.items() if v is not None and k != "sign")
    return ("<xml><appid>%s</appid><mch_id>%s</mch_id>%s<sign>%s</sign></xml>"
            % (params["appid"], params["mch_id"], body, params["sign"]))


def post_xml(url, data):
    req = urllib.request.Request(url, data=data.encode("utf-8"),
                                 headers={"Content-Type": "text/xml", "User-Agent": "lenscabin-audit"})
    return urllib.request.urlopen(req, timeout=20).read().decode("utf-8", "ignore")


def parse(xml_text):
    root = ET.fromstring(xml_text)
    return {c.tag: (c.text or "") for c in root}


def query(order_no, mch, appid, key):
    p = {
        "appid": appid,
        "mch_id": mch,
        "out_trade_no": order_no,
        "nonce_str": "".join(random.choice(string.ascii_letters + string.digits) for _ in range(16)),
    }
    p["sign"] = sign(p, key)
    body = post_xml("https://api.mch.weixin.qq.com/pay/orderquery", to_xml(p))
    r = parse(body)
    keep = ["return_code", "return_msg", "result_code", "err_code", "err_code_des",
            "out_trade_no", "transaction_id", "trade_state", "trade_state_desc",
            "total_fee", "cash_fee", "time_end", "openid"]
    return {k: r.get(k, "") for k in keep if r.get(k, "") != ""}


if __name__ == "__main__":
    mch, appid, key = load_cfg()
    print("MERCHANT=%s APPID=%s KEY_LEN=%d" % (mch, appid, len(key)))
    orders = sys.argv[1:]
    if not orders:
        rows = mysql_one(
            "SELECT id, CONCAT(IFNULL(total_amount,''),'|',"
            "SUBSTRING_INDEX(remark,'：',-1)) FROM lc_store_quota_purchase "
            "WHERE payment_status='PENDING' ORDER BY id;")
        for line in rows.splitlines():
            pid, rest = line.split("\t")[:2]
            amt, ono = rest.split("|")[:2]
            orders.append(ono.strip() + "@" + pid + "@" + amt)
    for item in orders:
        parts = item.split("@")
        ono = parts[0]
        print("\n--- out_trade_no=%s order_id=%s amount=%s ---"
              % (ono, parts[1] if len(parts) > 1 else "-", parts[2] if len(parts) > 2 else "-"))
        try:
            res = query(ono, mch, appid, key)
            for k in ["return_code", "return_msg", "result_code", "err_code", "err_code_des",
                      "trade_state", "trade_state_desc", "transaction_id", "total_fee",
                      "cash_fee", "time_end", "openid"]:
                if k in res:
                    print("  %-18s = %s" % (k, res[k]))
        except Exception as e:
            print("  QUERY_ERROR: %r" % (e,))
        time.sleep(0.6)
