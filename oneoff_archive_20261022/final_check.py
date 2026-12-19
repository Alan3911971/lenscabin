#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""清理多余 site-api 实例 + 最终状态确认"""
import paramiko, time, sys

HOST = "121.229.160.2"; PORT = 5366; USER = "root"
KEY = r"C:\Users\Administrator\.ssh\lenscabin_5366_key"

def main():
    ssh = paramiko.SSHClient()
    ssh.set_missing_host_key_policy(paramiko.AutoAddPolicy())
    ssh.connect(HOST, PORT, USER, key_filename=KEY, timeout=30)

    def run(cmd, t=60):
        print(">>", cmd[:200])
        stdin, stdout, stderr = ssh.exec_command(cmd, timeout=t)
        stdin.close()
        out = stdout.read().decode("utf-8", "replace")
        err = stderr.read().decode("utf-8", "replace")
        if out.strip(): print(out.strip()[-2000:])
        if err.strip(): print("ERR:", err.strip()[-1200:])
        return out

    print("=== 1. site-api 实例 ===")
    run("ps -ef | grep 'mod-site-api.jar' | grep -v grep | awk '{print $2, $3, $0}' | cut -c1-160")

    print("=== 2. 杀掉未监听 8081 的多余实例 ===")
    run("""for p in $(ps -ef | grep 'mod-site-api.jar' | grep -v grep | awk '{print $2}'); do
             if ! ss -tlnp 2>/dev/null | grep -q "pid=$p"; then echo "kill extra $p"; kill -9 $p 2>/dev/null || true; fi
           done""")
    time.sleep(3)
    run("ps -ef | grep 'mod-site-api.jar' | grep -v grep | awk '{print $2}' | wc -l")

    print("=== 3. 最终状态 ===")
    run("ss -tlnp | grep -E '8081|8089|8090'")
    run("curl -s -m 5 http://localhost:8081/api/v1/health")
    run("curl -s -m 5 -o /dev/null -w 'admin:%{http_code}\\n' http://localhost:8089/admin/login")
    run("curl -s -m 5 -o /dev/null -w 'merchant:%{http_code}\\n' http://localhost:8090/merchant/login")
    run("""mysql -ulenscabin_com -p'${DB_PASSWORD:CHANGE_ME_SEE_SERVER}' lenscabin_com -e "SHOW TABLES LIKE 'lc_frame%'; SELECT COUNT(*) AS frame_products FROM lc_merchant_product WHERE type='FRAME';" 2>&1 | grep -v Warning""")
    ssh.close()
    print("=== DONE ===")

if __name__ == "__main__":
    main()
