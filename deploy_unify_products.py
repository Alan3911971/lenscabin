#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""部署 lenscabin 商品库统一改造版 (mod-site-api/mod-admin/mod-merchant) + 生产删 lc_frame"""
import paramiko, os, sys, time

HOST = "121.229.160.2"
PORT = 5366
USER = "root"
KEY = r"C:\Users\Administrator\.ssh\lenscabin_5366_key"

LOCAL = {
    "mod-site-api.jar":   r"D:\workspace-java\lenscabin-platform\mod-site-api\target\mod-site-api-1.0.0-SNAPSHOT.jar",
    "mod-admin.jar":      r"D:\workspace-java\lenscabin-platform\mod-admin\target\mod-admin-1.0.0-SNAPSHOT.jar",
    "mod-merchant.jar":   r"D:\workspace-java\lenscabin-platform\mod-merchant\target\mod-merchant-1.0.0-SNAPSHOT.jar",
}
SERVICES = ["mod-site-api", "mod-admin", "mod-merchant"]
TS = time.strftime("%Y%m%d-%H%M")

def main():
    ssh = paramiko.SSHClient()
    ssh.set_missing_host_key_policy(paramiko.AutoAddPolicy())
    ssh.connect(HOST, PORT, USER, key_filename=KEY, timeout=30)
    sftp = ssh.open_sftp()

    print("=== 1. 上传 jar 到 /tmp ===")
    for name, path in LOCAL.items():
        if not os.path.exists(path):
            print("MISSING local:", path); sys.exit(1)
        print("upload", name, f"{os.path.getsize(path)/1e6:.1f}MB")
        sftp.put(path, f"/tmp/{name}")
    sftp.close()

    def run(cmd, t=180):
        print(">>", cmd[:200])
        stdin, stdout, stderr = ssh.exec_command(cmd, timeout=t)
        out = stdout.read().decode("utf-8", "replace")
        err = stderr.read().decode("utf-8", "replace")
        if out.strip(): print(out.strip()[-3000:])
        if err.strip(): print("ERR:", err.strip()[-2000:])
        return out

    print("=== 2. 备份旧 jar ===")
    run("cd /opt/lenscabin && for m in mod-site-api mod-admin mod-merchant; do [ -f $m.jar ] && cp $m.jar $m.jar.bak-%s; done" % TS)

    print("=== 3. 停服务 ===")
    for s in SERVICES:
        run(f"pkill -f 'java -jar {s}.jar' || true")
    time.sleep(3)

    print("=== 4. 换新 jar + 启动 ===")
    cfgs = {
        "mod-site-api":  ("application-prod.yml",       "api.log"),
        "mod-admin":     ("application-admin-prod.yml", "admin.log"),
        "mod-merchant":  ("application-factory-prod.yml","merchant.log"),
    }
    for s in SERVICES:
        yml, log = cfgs[s]
        run(f"cd /opt/lenscabin && mv /tmp/{s}.jar {s}.jar && "
            f"setsid nohup java -jar {s}.jar --spring.profiles.active=prod "
            f"--spring.config.additional-location=file:/opt/lenscabin/config/{yml} "
            f">> logs/{log} 2>&1 < /dev/null & disown")

    print("=== 5. 等待启动 + 健康检查 ===")
    time.sleep(25)
    run("ps -ef | grep -E 'java -jar mod-(site-api|admin|merchant)' | grep -v grep | awk '{print $NF, $2}'")
    run("curl -s -m 5 http://localhost:8081/api/v1/health || echo api-down")
    run("curl -s -m 5 -o /dev/null -w 'admin:%{http_code}\\n' http://localhost:8089/admin/login")
    run("curl -s -m 5 -o /dev/null -w 'merchant:%{http_code}\\n' http://localhost:8090/merchant/login")

    print("=== 6. 备份 lc_frame 数据 + DROP 表 ===")
    run("""mysql -ulenscabin_com -p'${DB_PASSWORD:CHANGE_ME_SEE_SERVER}' lenscabin_com -e "CREATE TABLE lc_frame_bak_%s AS SELECT * FROM lc_frame; DROP TABLE lc_frame;" 2>&1 | grep -v Warning""" % TS.replace("-", ""))
    run("mysql -ulenscabin_com -p'${DB_PASSWORD:CHANGE_ME_SEE_SERVER}' lenscabin_com -e \"SHOW TABLES LIKE 'lc_frame%';\" 2>&1 | grep -v Warning")

    ssh.close()
    print("=== DONE ===")

if __name__ == "__main__":
    main()
