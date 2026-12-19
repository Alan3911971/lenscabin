# -*- coding: utf-8 -*-
"""对比本地与线上 merchant/admin jar 类清单差异"""
import paramiko, io, zipfile, os

HOST = "121.229.160.2"; PORT = 5366; USER = "root"
KEY = r"C:\Users\Administrator\.ssh\lenscabin_5366_key"

BASE = r"D:\workspace-java\lenscabin-platform"
MODS = {
    "merchant": ("/opt/lenscabin/mod-merchant.jar", os.path.join(BASE, "mod-merchant", "target", "mod-merchant-1.0.0-SNAPSHOT.jar")),
    "admin": ("/opt/lenscabin/mod-admin.jar", os.path.join(BASE, "mod-admin", "target", "mod-admin-1.0.0-SNAPSHOT.jar")),
}

cli = paramiko.SSHClient()
cli.set_missing_host_key_policy(paramiko.AutoAddPolicy())
cli.connect(HOST, port=PORT, username=USER, key_filename=KEY, timeout=30)

for name, (remote_jar, local_jar) in MODS.items():
    # 线上清单
    cmd = "unzip -Z1 %s 'BOOT-INF/classes/*.class' | sed 's|BOOT-INF/classes/||' | sort > /tmp/online_%s_classes.txt && wc -l /tmp/online_%s_classes.txt" % (remote_jar, name, name)
    stdin, stdout, stderr = cli.exec_command(cmd, timeout=120)
    out = stdout.read().decode("utf-8","replace") + stderr.read().decode("utf-8","replace")
    sftp = cli.open_sftp()
    sftp.get("/tmp/online_%s_classes.txt" % name, os.path.join(BASE, "_e2e", "online_%s_classes.txt" % name))
    sftp.close()
    # 本地清单
    lines = []
    with zipfile.ZipFile(local_jar) as z:
        for n in z.namelist():
            if n.startswith("BOOT-INF/classes/") and n.endswith(".class"):
                lines.append(n.replace("BOOT-INF/classes/", ""))
    with io.open(os.path.join(BASE, "_e2e", "local_%s_classes.txt" % name), "w", encoding="utf-8") as f:
        f.write("\n".join(sorted(lines)))
    print("== %s == %s local=%d" % (name, out.strip().splitlines()[-1], len(lines)))

cli.close()
print("done")
