# -*- coding: utf-8 -*-
"""对比本地与线上 mod-site-api.jar 类清单差异 + 查 8080 进程"""
import paramiko, io, subprocess, os

HOST = "121.229.160.2"; PORT = 5366; USER = "root"
KEY = r"C:\Users\Administrator\.ssh\lenscabin_5366_key"

cli = paramiko.SSHClient()
cli.set_missing_host_key_policy(paramiko.AutoAddPolicy())
cli.connect(HOST, port=PORT, username=USER, key_filename=KEY, timeout=30)

# 8080 进程身份
stdin, stdout, stderr = cli.exec_command("ps -p 3782657 -o pid,etime,cmd --no-headers; ss -tlnp | grep 8080", timeout=30)
out = stdout.read().decode("utf-8","replace") + stderr.read().decode("utf-8","replace")

# 线上 jar 类清单（BOOT-INF/classes 下 .class 相对路径）
stdin, stdout, stderr = cli.exec_command("cd /opt/lenscabin && unzip -Z1 mod-site-api.jar 'BOOT-INF/classes/*.class' | sed 's|BOOT-INF/classes/||' | sort > /tmp/online_site_classes.txt && wc -l /tmp/online_site_classes.txt", timeout=120)
out += "\n" + (stdout.read().decode("utf-8","replace") + stderr.read().decode("utf-8","replace"))
# 拉取清单
sftp = cli.open_sftp()
sftp.get("/tmp/online_site_classes.txt", r"D:\workspace-java\lenscabin-platform\_e2e\online_site_classes.txt")
sftp.close()
cli.close()

# 本地 jar 类清单（zipfile，不依赖 unzip）
import zipfile
local_jar = r"D:\workspace-java\lenscabin-platform\mod-site-api\target\mod-site-api-1.0.0-SNAPSHOT.jar"
lines = []
with zipfile.ZipFile(local_jar) as z:
    for n in z.namelist():
        if n.startswith("BOOT-INF/classes/") and n.endswith(".class"):
            lines.append(n.replace("BOOT-INF/classes/", ""))
with io.open(r"D:\workspace-java\lenscabin-platform\_e2e\local_site_classes.txt","w",encoding="utf-8") as f:
    f.write("\n".join(sorted(lines)))
print("online_lines=", out.strip().splitlines()[-1])
print("local_lines=", len(lines))
print("8080info=", out[:500])
