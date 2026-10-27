#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
火山方舟（ark）对话通道探测：用 lc_saas_config 的 ai.api_url / ai.api_key，
逐个试候选模型名，判定是否可作为 OmniRoute 503 时的真实兜底。密钥不回显。
"""
import json
import subprocess
import urllib.error
import urllib.request

MYSQL = "mysql -ulenscabin_com -p{PW} lenscabin_com -N -B -e \"{SQL}\""
MODELS = [
    "deepseek-v4-1-flash-261017",
    "deepseek-v4-1-flash-economy-261017",
    "deepseek-v4-pro-ga-260813",
    "glm-5-3-flash-260828",
]


def sh(cmd):
    return subprocess.check_output(cmd, shell=True, stderr=subprocess.DEVNULL).decode("utf-8", "ignore")


def cfg(key):
    pw = sh('head -1 /root/mysql_pw_20261022.txt | sed "s/.*: //"').strip()
    return sh(MYSQL.format(PW=pw, SQL="SELECT config_value FROM lc_saas_config WHERE config_key='%s' LIMIT 1;" % key)).strip()


url = cfg("ai.api_url")
key = cfg("ai.api_key")
print("URL=%s KEY_LEN=%d" % (url, len(key)))

for m in MODELS:
    body = {
        "model": m,
        "messages": [
            {"role": "system", "content": "只回复两个字：收到"},
            {"role": "user", "content": "连通性测试"},
        ],
        "max_tokens": 32,
    }
    req = urllib.request.Request(url, data=json.dumps(body, ensure_ascii=False).encode("utf-8"),
                                 method="POST",
                                 headers={"Content-Type": "application/json",
                                          "Authorization": "Bearer " + key})
    print("\n--- model=%s ---" % m)
    try:
        r = urllib.request.urlopen(req, timeout=60)
        txt = r.read().decode("utf-8", "ignore")
        j = json.loads(txt)
        ch = (j.get("choices") or [{}])[0].get("message", {}).get("content", "")
        print("  HTTP=%d content=%r" % (r.status, ch[:60]))
        print("  usage=%s echo=%s" % (j.get("usage"), j.get("model")))
    except urllib.error.HTTPError as e:
        print("  HTTP=%d body=%s" % (e.code, e.read().decode("utf-8", "ignore")[:220]))
    except Exception as e:
        print("  ERROR=%r" % (e,))
