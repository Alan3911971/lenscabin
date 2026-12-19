#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""查 OmniRoute 中转站 /v1/models，看有没有真正可用的模型名。"""
import json
import subprocess
import urllib.request

MYSQL = "mysql -ulenscabin_com -p{PW} lenscabin_com -N -B -e \"{SQL}\""


def sh(cmd):
    return subprocess.check_output(cmd, shell=True, stderr=subprocess.DEVNULL).decode("utf-8", "ignore")


def cfg(key):
    pw = sh('head -1 /root/mysql_pw_20261022.txt | sed "s/.*: //"').strip()
    return sh(MYSQL.format(PW=pw, SQL="SELECT config_value FROM lc_saas_config WHERE config_key='%s' LIMIT 1;" % key)).strip()


url = cfg("ai.omniroute.api_url").replace("/chat/completions", "/models")
key = cfg("ai.omniroute.api_key")
print("URL=%s" % url)
req = urllib.request.Request(url, headers={"Authorization": "Bearer " + key})
try:
    r = urllib.request.urlopen(req, timeout=30)
    d = json.loads(r.read().decode("utf-8", "ignore"))
    ms = d.get("data") or d.get("models") or []
    print("HTTP=%d models=%d" % (r.status, len(ms)))
    for m in ms:
        mid = m.get("id") if isinstance(m, dict) else str(m)
        print("  ", mid)
except Exception as e:
    print("ERR %r" % (e,))
    if hasattr(e, "read"):
        print("body:", e.read().decode("utf-8", "ignore")[:300])
