#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""完成部署: 启动 mod-admin / mod-merchant(换新jar) + 删 lc_frame + 最终验证"""
import paramiko, time, sys

HOST = "121.229.160.2"; PORT = 5366; USER = "root"
KEY = r"C:\Users\Administrator\.ssh\lenscabin_5366_key"
TS = time.strftime("%Y%m%d-%H%M")

def main():
    ssh = paramiko.SSHClient()
    ssh.set_missing_host_key_policy(paramiko.AutoAddPolicy())
    ssh.connect(HOST, PORT, USER, key_filename=KEY, timeout=30)

    def run(cmd, t=120):
        print(">>", cmd[:180])
        stdin, stdout, stderr = ssh.exec_command(cmd, timeout=t)
        stdin.close()
        out = stdout.read().decode("utf-8", "replace")
        err = stderr.read().decode("utf-8", "replace")
        if out.strip(): print(out.strip()[-2500:])
        if err.strip(): print("ERR:", err.strip()[-1500:])
        return out

    # 启动后台服务: 用 sh -c 包裹 & 并立即返回, 避免 channel 挂起
    def start_bg(cmd):
        full = f"sh -c '{cmd} >/dev/null 2>&1 &' ; echo __STARTED__"
        print(">>", full[:160])
        stdin, stdout, stderr = ssh.exec_command(full, timeout=30)
        stdin.close()
        try:
            out = stdout.read().decode("utf-8", "replace")
            print("out:", out.strip()[-500:])
        except Exception as e:
            print("read-warn:", e)
        return

    print("=== 1. 当前 java 进程 ===")
    run("ps -ef | grep java | grep -v grep | awk '{print $2, $0}' | cut -c1-160")

    print("=== 2. 启动 mod-admin ===")
    start_bg("cd /opt/lenscabin && mv /tmp/mod-admin.jar mod-admin.jar && setsid nohup java -jar mod-admin.jar --spring.profiles.active=prod --spring.config.additional-location=file:/opt/lenscabin/config/application-admin-prod.yml >> logs/admin.log 2>&1 < /dev/null")

    print("=== 3. 启动 mod-merchant ===")
    start_bg("cd /opt/lenscabin && mv /tmp/mod-merchant.jar mod-merchant.jar && setsid nohup java -jar mod-merchant.jar --spring.profiles.active=prod --spring.config.additional-location=file:/opt/lenscabin/config/application-factory-prod.yml >> logs/merchant.log 2>&1 < /dev/null")

    print("=== 4. 等待 40s 启动 ===")
    time.sleep(40)
    run("ps -ef | grep -E 'java -jar mod-(site-api|admin|merchant)' | grep -v grep | awk '{print $2, $NF}'")
    run("ls -la /opt/lenscabin/mod-{site-api,admin,merchant}.jar")
    run("for m in api admin merchant; do echo \"-- $m --\"; tail -3 /opt/lenscabin/logs/$m.log 2>/dev/null; done")

    print("=== 5. 健康检查 ===")
    run("curl -s -m 5 http://localhost:8081/api/v1/health || echo api-down")
    run("curl -s -m 5 -o /dev/null -w 'admin:%{http_code}\\n' http://localhost:8089/admin/login")
    run("curl -s -m 5 -o /dev/null -w 'merchant:%{http_code}\\n' http://localhost:8090/merchant/login")

    print("=== 6. lc_frame 备份 + DROP ===")
    run("""mysql -ulenscabin_com -p'${DB_PASSWORD:CHANGE_ME_SEE_SERVER}' lenscabin_com -e "SELECT COUNT(*) AS frame_rows FROM lc_frame;" 2>&1 | grep -v Warning""")
    run("""mysql -ulenscabin_com -p'${DB_PASSWORD:CHANGE_ME_SEE_SERVER}' lenscabin_com -e "CREATE TABLE lc_frame_bak_%s AS SELECT * FROM lc_frame; DROP TABLE lc_frame;" 2>&1 | grep -v Warning""" % TS.replace("-", ""))
    run("""mysql -ulenscabin_com -p'${DB_PASSWORD:CHANGE_ME_SEE_SERVER}' lenscabin_com -e "SHOW TABLES LIKE 'lc_frame%';" 2>&1 | grep -v Warning""")

    ssh.close()
    print("=== DONE ===")

if __name__ == "__main__":
    main()
