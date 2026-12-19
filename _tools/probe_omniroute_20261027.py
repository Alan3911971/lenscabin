#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
OmniRoute 通道探测：用 lc_saas_config 里的真实配置，对同一句话分别用
high-availability 与 minimax-cn/MiniMax-Text-01 各请求一次，判定 503 是「模型名错」
还是「中转站整体没 key」。密钥不回显。
"""
import json
import subprocess

MYSQL = ("mysql -ulenscabin_com -p{PW} lenscabin_com -N -B -e \"{SQL}\"")

MODELS = ["high-availability", "minimax-cn/MiniMax-Text-01"]


def sh(cmd):
    return subprocess.check_output(cmd, shell=True, stderr=subprocess.DEVNULL).decode("utf-8", "ignore")


def cfg(key):
    pw = sh('head -1 /root/mysql_pw_20261022.txt | sed "s/.*: //"').strip()
    sql = "SELECT config_value FROM lc_saas_config WHERE config_key='%s' LIMIT 1;" % key
    return sh(MYSQL.format(PW=pw, SQL=sql)).strip()


url = cfg("ai.omniroute.api_url")
api_key = cfg("ai.omniroute.api_key")
print("URL=%s KEY_LEN=%d" % (url, len(api_key)))

payload_tpl = {
    "messages": [
        {"role": "system", "content": "只回复两个字：收到"},
        {"role": "user", "content": "测试连通性"},
    ],
    "max_tokens": 32,
    "temperature": 0.2,
}

for m in MODELS:
    body = dict(payload_tpl)
    body["model"] = m
    # 用 python 自带的 urllib，避免依赖 requests
    import urllib.request
    import urllib.error

    data = json.dumps(body, ensure_ascii=False).encode("utf-8")
    req = urllib.request.Request(url, data=data, method="POST", headers={
        "Content-Type": "application/json",
        "Authorization": "Bearer " + api_key,
    })
    print("\n--- model=%s ---" % m)
    try:
        resp = urllib.request.urlopen(req, timeout=90)
        txt = resp.read().decode("utf-8", "ignore")
        print("  HTTP=%d" % resp.status)
        try:
            j = json.loads(txt)
            ch = (j.get("choices") or [{}])[0].get("message", {}).get("content", "")
            print("  content=%r" % ch[:80])
            print("  usage=%s" % (j.get("usage"),))
            print("  model_echo=%s" % j.get("model"))
        except Exception:
            print("  raw=%s" % txt[:300])
    except urllib.error.HTTPError as e:
        txt = e.read().decode("utf-8", "ignore")
        print("  HTTP=%d" % e.code)
        print("  body=%s" % txt[:400])
    except Exception as e:
        print("  ERROR=%r" % (e,))
