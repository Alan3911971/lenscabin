#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""查生产: FRAME 商品数据 + 试戴推荐接口返回 + 商家后台列表接口返回 对比金额"""
import paramiko, json, time

HOST = "121.229.160.2"; PORT = 5366; USER = "root"
KEY = r"C:\Users\Administrator\.ssh\lenscabin_5366_key"

def main():
    ssh = paramiko.SSHClient()
    ssh.set_missing_host_key_policy(paramiko.AutoAddPolicy())
    ssh.connect(HOST, PORT, USER, key_filename=KEY, timeout=30)

    def run(cmd, t=60):
        print(">>", cmd[:170])
        stdin, stdout, stderr = ssh.exec_command(cmd, timeout=t)
        stdin.close()
        out = stdout.read().decode("utf-8", "replace")
        err = stderr.read().decode("utf-8", "replace")
        if out.strip(): print(out.strip()[-4000:])
        if err.strip(): print("ERR:", err.strip()[-1500:])
        return out

    print("=== 1. 生产 FRAME 商品 (商品表) ===")
    run("""mysql -ulenscabin_com -p'${DB_PASSWORD:CHANGE_ME_SEE_SERVER}' lenscabin_com -e "SELECT id, factory_id, type, name, retail_price, market_price, supply_price, status, sort_order, is_recommend FROM lc_merchant_product WHERE type='FRAME' ORDER BY id;" 2>&1 | grep -v Warning""")

    print("=== 2. 生产全部商品数(按type) ===")
    run("""mysql -ulenscabin_com -p'${DB_PASSWORD:CHANGE_ME_SEE_SERVER}' lenscabin_com -e "SELECT type, COUNT(*) c, MIN(id) min_id, MAX(id) max_id FROM lc_merchant_product GROUP BY type;" 2>&1 | grep -v Warning""")

    print("=== 3. 试戴推荐接口 (本地8081) ===")
    run("""curl -s -m 10 -X POST 'http://localhost:8081/api/v1/tryon/studio/analyze' -H 'Content-Type: application/json' -d '{"photoBase64":"iVBORw0KGgo="}' | head -c 2500; echo""")

    ssh.close()
    print("=== DONE ===")

if __name__ == "__main__":
    main()
