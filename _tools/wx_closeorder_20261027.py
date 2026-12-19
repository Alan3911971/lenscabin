#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
微信支付 v2 closeorder：关闭未支付的预支付订单。
用途：链路验证下单后立刻关闭，避免留下悬挂的预支付单（关单后用户无法再付，账面干净）。
"""
import hashlib
import random
import string
import subprocess
import sys
import urllib.request
import xml.etree.ElementTree as ET

MYSQL = "mysql -ulenscabin_com -p{PW} lenscabin_com -N -B -e \"{SQL}\""


def sh(cmd):
    return subprocess.check_output(cmd, shell=True, stderr=subprocess.DEVNULL).decode("utf-8", "ignore")


def mysql_one(sql):
    pw = sh('head -1 /root/mysql_pw_20261022.txt | sed "s/.*: //"').strip()
    return sh(MYSQL.format(PW=pw, SQL=sql)).strip()


def sign(params, key):
    items = sorted((k, v) for k, v in params.items() if k != "sign" and v not in (None, ""))
    raw = "&".join("%s=%s" % (k, v) for k, v in items) + "&key=" + key
    return hashlib.md5(raw.encode("utf-8")).hexdigest().upper()


def to_xml(p):
    inner = "".join("<%s>%s</%s>" % (k, v, k) for k, v in p.items() if k != "sign")
    return "<xml>%s<sign>%s</sign></xml>" % (inner, p["sign"])


def parse(t):
    r = ET.fromstring(t)
    return {c.tag: (c.text or "") for c in r}


if __name__ == "__main__":
    mch, appid, key = mysql_one(
        "SELECT mch_id, app_id, apiv2key FROM lc_wechat_pay_config WHERE enabled=1 LIMIT 1;"
    ).split("\t")[:3]
    for ono in sys.argv[1:]:
        p = {
            "appid": appid.strip(),
            "mch_id": mch.strip(),
            "out_trade_no": ono,
            "nonce_str": "".join(random.choice(string.ascii_letters + string.digits) for _ in range(16)),
        }
        p["sign"] = sign(p, key.strip())
        req = urllib.request.Request("https://api.mch.weixin.qq.com/pay/closeorder",
                                     data=to_xml(p).encode("utf-8"),
                                     headers={"Content-Type": "text/xml", "User-Agent": "lenscabin-audit"})
        res = parse(urllib.request.urlopen(req, timeout=20).read().decode("utf-8", "ignore"))
        print("close %s -> return_code=%s return_msg=%s result_code=%s err_code=%s %s"
              % (ono, res.get("return_code", ""), res.get("return_msg", ""),
                 res.get("result_code", ""), res.get("err_code", ""), res.get("err_code_des", "")))
