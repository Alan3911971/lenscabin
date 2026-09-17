#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""确认生产 site-api 进程唯一 + 再测一次接口"""
import paramiko, time

HOST = "121.229.160.2"; PORT = 5366; USER = "root"
KEY = r"C:\Users\Administrator\.ssh\lenscabin_5366_key"

def main():
    ssh = paramiko.SSHClient()
    ssh.set_missing_host_key_policy(paramiko.AutoAddPolicy())
    ssh.connect(HOST, PORT, USER, key_filename=KEY, timeout=30)
    def run(cmd, t=40):
        print(">>", cmd[:150])
        stdin, stdout, stderr = ssh.exec_command(cmd, timeout=t)
        stdin.close()
        out = stdout.read().decode("utf-8", "replace")
        err = stderr.read().decode("utf-8", "replace")
        if out.strip(): print(out.strip()[-1500:])
        if err.strip(): print("ERR:", err.strip()[-800:])
    run("ps -ef | grep 'java.*mod-site-api\\.jar' | grep -v grep")
    run("curl -s -m 8 -X POST 'http://localhost:8081/api/v1/tryon/studio/analyze' -H 'Content-Type: application/json' -d '{\"photoBase64\":\"iVBORw0KGgo=\"}' | python3 -c \"import sys,json; d=json.load(sys.stdin); print('success:',d.get('success')); [print(g['type'], [ (p['id'],p['name'],p['price'],p.get('marketPrice')) for p in g['products']]) for g in d.get('groups',[])]\"")
    ssh.close()
    print("=== DONE ===")

if __name__ == "__main__":
    main()
