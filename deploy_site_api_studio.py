#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""部署 mod-site-api (试戴接口统一商品库)"""
import paramiko, os, time

HOST = "121.229.160.2"; PORT = 5366; USER = "root"
KEY = r"C:\Users\Administrator\.ssh\lenscabin_5366_key"
LOCAL = r"D:\workspace-java\lenscabin-platform\mod-site-api\target\mod-site-api-1.0.0-SNAPSHOT.jar"

def main():
    ssh = paramiko.SSHClient()
    ssh.set_missing_host_key_policy(paramiko.AutoAddPolicy())
    ssh.connect(HOST, PORT, USER, key_filename=KEY, timeout=30)

    def run(cmd, t=60):
        print(">>", cmd[:180])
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

    print("=== 1. 上传 jar ===")
    sftp = ssh.open_sftp()
    print("size:", f"{os.path.getsize(LOCAL)/1e6:.1f}MB")
    sftp.put(LOCAL, "/tmp/mod-site-api.jar")
    sftp.close()

    print("=== 2. 备份 + 停旧 + 换包 ===")
    ts = time.strftime("%Y%m%d-%H%M")
    run("cd /opt/lenscabin && cp mod-site-api.jar mod-site-api.jar.bak-%s && mv /tmp/mod-site-api.jar mod-site-api.jar" % ts)
    run("""for p in $(ps -ef | grep 'java.*mod-site-api\\.jar' | grep -v grep | awk '{print $2}'); do kill -9 $p 2>/dev/null || true; done""")
    time.sleep(3)

    print("=== 3. 启动 ===")
    start_bg("cd /opt/lenscabin && setsid nohup java -jar mod-site-api.jar --spring.profiles.active=prod --spring.config.additional-location=file:/opt/lenscabin/config/application-prod.yml >> logs/api.log 2>&1 < /dev/null")

    print("=== 4. 等待 55s ===")
    time.sleep(55)

    print("=== 5. 健康 + 接口验证 ===")
    run("ss -tlnp | grep 8081")
    run("curl -s -m 5 http://localhost:8081/api/v1/health")
    print("--- analyze 推荐（应为商品表数据）---")
    run("""curl -s -m 10 -X POST 'http://localhost:8081/api/v1/tryon/studio/analyze' -H 'Content-Type: application/json' -d '{"photoBase64":"iVBORw0KGgo="}' | head -c 1800; echo""")
    print("--- 日志尾部 ---")
    run("tail -5 /opt/lenscabin/logs/api.log")
    ssh.close()
    print("=== DONE ===")

if __name__ == "__main__":
    main()
