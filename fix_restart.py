#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""排查并修复 site-api 端口占用 + 重启 merchant"""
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
        if out.strip(): print(out.strip()[-2500:])
        if err.strip(): print("ERR:", err.strip()[-1500:])
        return out

    def start_bg(cmd):
        full = f"sh -c '{cmd} >/dev/null 2>&1 &' ; echo __STARTED__"
        stdin, stdout, stderr = ssh.exec_command(full, timeout=30)
        stdin.close()
        try:
            out = stdout.read().decode("utf-8", "replace")
            print("out:", out.strip()[-300:])
        except Exception as e:
            print("read-warn:", e)

    print("=== 1. 完整进程信息 ===")
    run("ps -ef | grep -E 'java' | grep -v grep | cut -c1-200")

    print("=== 2. 8081 端口监听者 ===")
    run("ss -tlnp | grep -E '8081|8089|8090'")

    print("=== 3. 杀旧 site-api(/www/wwwroot 3784078) 与可能残留的 3817706 ===")
    run("pkill -f '/www/wwwroot.*mod-site-api' || true; pkill -f 'java -jar mod-site-api.jar' || true")
    time.sleep(4)

    print("=== 4. 重启 /opt/lenscabin/mod-site-api.jar ===")
    start_bg("cd /opt/lenscabin && setsid nohup java -jar mod-site-api.jar --spring.profiles.active=prod --spring.config.additional-location=file:/opt/lenscabin/config/application-prod.yml >> logs/api.log 2>&1 < /dev/null")

    print("=== 5. 杀旧 merchant(3808771) ===")
    run("pkill -f 'java -jar mod-merchant.jar' || true")
    time.sleep(3)

    print("=== 6. 重启 mod-merchant ===")
    start_bg("cd /opt/lenscabin && setsid nohup java -jar mod-merchant.jar --spring.profiles.active=prod --spring.config.additional-location=file:/opt/lenscabin/config/application-factory-prod.yml >> logs/merchant.log 2>&1 < /dev/null")

    print("=== 7. 等待 50s ===")
    time.sleep(50)

    print("=== 8. 进程 + 端口 + 健康 ===")
    run("ps -ef | grep -E 'java -jar mod-(site-api|admin|merchant)' | grep -v grep | awk '{print $2, $NF}' | cut -c1-120")
    run("ss -tlnp | grep -E '8081|8089|8090'")
    run("curl -s -m 5 http://localhost:8081/api/v1/health || echo api-down")
    run("curl -s -m 5 -o /dev/null -w 'admin:%{http_code}\\n' http://localhost:8089/admin/login")
    run("curl -s -m 5 -o /dev/null -w 'merchant:%{http_code}\\n' http://localhost:8090/merchant/login")
    run("for m in api merchant; do echo \"-- $m --\"; tail -4 /opt/lenscabin/logs/$m.log 2>/dev/null; done")

    ssh.close()
    print("=== DONE ===")

if __name__ == "__main__":
    main()
