#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""最终修复: 按 PID 杀旧进程, 重启 mod-site-api / mod-merchant, 验证全部服务与接口"""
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

    def start_bg(cmd):
        full = f"sh -c '{cmd} >/dev/null 2>&1 &' ; echo __STARTED__"
        stdin, stdout, stderr = ssh.exec_command(full, timeout=30)
        stdin.close()
        try:
            out = stdout.read().decode("utf-8", "replace")
            print("out:", out.strip()[-300:])
        except Exception as e:
            print("read-warn:", e)

    print("=== 1. 按 PID 杀 site-api/merchant (先按命令行找 PID) ===")
    run("""for p in $(ps -ef | grep -E 'java.*(mod-site-api|mod-merchant)\\.jar' | grep -v grep | awk '{print $2}'); do echo "kill $p"; kill -9 $p 2>/dev/null || true; done""")
    time.sleep(4)
    run("ps -ef | grep -E 'java.*mod-(site-api|merchant)\\.jar' | grep -v grep | awk '{print $2, $NF}' | cut -c1-120 || echo none")

    print("=== 2. 启动 mod-site-api (新jar已就位) ===")
    start_bg("cd /opt/lenscabin && setsid nohup java -jar mod-site-api.jar --spring.profiles.active=prod --spring.config.additional-location=file:/opt/lenscabin/config/application-prod.yml >> logs/api.log 2>&1 < /dev/null")

    print("=== 3. 启动 mod-merchant (新jar已就位) ===")
    start_bg("cd /opt/lenscabin && setsid nohup java -jar mod-merchant.jar --spring.profiles.active=prod --spring.config.additional-location=file:/opt/lenscabin/config/application-factory-prod.yml >> logs/merchant.log 2>&1 < /dev/null")

    print("=== 4. 等待 60s ===")
    time.sleep(60)

    print("=== 5. 进程/端口/健康 ===")
    run("ps -ef | grep -E 'java.*mod-(site-api|admin|merchant)\\.jar' | grep -v grep | awk '{print $2, $NF}' | cut -c1-130")
    run("ss -tlnp | grep -E '8081|8089|8090'")
    run("curl -s -m 5 http://localhost:8081/api/v1/health || echo api-down")
    run("curl -s -m 5 -o /dev/null -w 'admin:%{http_code}\\n' http://localhost:8089/admin/login")
    run("curl -s -m 5 -o /dev/null -w 'merchant:%{http_code}\\n' http://localhost:8090/merchant/login")

    print("=== 6. 验证新代码接口: 门店镜架接口(商品表) ===")
    run("curl -s -m 8 'http://localhost:8081/api/v1/store/1/frames' | head -c 1200; echo")
    print("=== 7. 日志尾部 ===")
    run("for m in api merchant; do echo \"-- $m --\"; tail -4 /opt/lenscabin/logs/$m.log 2>/dev/null; done")

    ssh.close()
    print("=== DONE ===")

if __name__ == "__main__":
    main()
