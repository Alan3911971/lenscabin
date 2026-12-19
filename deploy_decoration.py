# -*- coding: utf-8 -*-
"""部署 mod-site-api + mod-admin 到生产"""
import paramiko, os, time

HOST="121.229.160.2"; PORT=5366
KEY=r"C:\Users\Administrator\.ssh\lenscabin_5366_key"
LOCAL=r"D:\workspace-java\lenscabin-platform"

def run(ssh, cmd):
    i,o,e = ssh.exec_command(cmd, timeout=120)
    out = o.read().decode("utf-8","replace")
    err = e.read().decode("utf-8","replace")
    return out, err

ssh = paramiko.SSHClient()
ssh.set_missing_host_key_policy(paramiko.AutoAddPolicy())
ssh.connect(HOST, port=PORT, username="root", key_filename=KEY, timeout=30)

jobs = [
    ("mod-site-api", "mod-site-api-1.0.0-SNAPSHOT.jar", "application-prod.yml", "api.log", 8081),
    ("mod-admin",    "mod-admin-1.0.0-SNAPSHOT.jar",    "application-admin-prod.yml", "admin.log", 8089),
]
sftp = ssh.open_sftp()
for name, jar, yml, log, port in jobs:
    local_jar = os.path.join(LOCAL, "mod-" + name.replace("mod-","") , "target", jar) if False else os.path.join(LOCAL, "mod-" + name.split("-")[1], "target", jar)
    # 简化：jar 路径 mod-site-api/target/xxx.jar
    if name == "mod-site-api":
        local_jar = os.path.join(LOCAL, "mod-site-api", "target", jar)
    else:
        local_jar = os.path.join(LOCAL, "mod-admin", "target", jar)
    print("=== deploy", name, "===")
    # 备份旧 jar
    out, err = run(ssh, f"cp /opt/lenscabin/{name}.jar /opt/lenscabin/{name}.jar.bak-$(date +%Y%m%d%H%M) 2>/dev/null; echo ok")
    print("backup:", out.strip(), err.strip())
    # 上传新 jar
    sftp.put(local_jar, f"/opt/lenscabin/{name}.jar")
    print("uploaded", local_jar)
    # 找旧进程并停止
    out, err = run(ssh, f"ps -ef | grep {name}.jar | grep -v grep | awk '{{print $2}}'")
    pids = [l.strip() for l in out.splitlines() if l.strip()]
    for pid in pids:
        run(ssh, f"kill {pid}")
        print("killed pid", pid)
    time.sleep(3)
    # 启动新进程
    cmd = (f"cd /opt/lenscabin && setsid nohup java -jar {name}.jar "
           f"--spring.profiles.active=prod "
           f"--spring.config.additional-location=file:/opt/lenscabin/config/{yml} "
           f">> logs/{log} 2>&1 < /dev/null & disown; echo started")
    out, err = run(ssh, cmd)
    print("start cmd:", out.strip(), err.strip())
    time.sleep(2)
    # 健康检查（给应用启动时间）
    time.sleep(8)
    out, err = run(ssh, f"ps -ef | grep {name}.jar | grep -v grep | head -2")
    print("process:", out.strip())
    out, err = run(ssh, f"tail -5 /opt/lenscabin/logs/{log}")
    print("log tail:", out.strip())
sftp.close()
ssh.close()
print("ALL DEPLOYED")
