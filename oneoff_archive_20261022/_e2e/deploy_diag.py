# -*- coding: utf-8 -*-
"""诊断: admin 是否启动; site-api 是否 Started"""
import paramiko, io, time

HOST = "121.229.160.2"; PORT = 5366; USER = "root"
KEY = r"C:\Users\Administrator\.ssh\lenscabin_5366_key"

cmds = [
    ("admin_log", "tail -40 /var/log/mod-admin.log 2>&1"),
    ("admin_ps", "ps -eo pid,etime,cmd | grep -E 'mod-admin' | grep -v grep"),
    ("site_log", "tail -15 /opt/lenscabin/logs/api.log"),
    ("site_ps", "ps -eo pid,etime,cmd | grep -E 'mod-site-api' | grep -v grep"),
    ("ports_now", "ss -tlnp | grep -E ':(8080|8081|8090)' "),
]

out = {}
cli = paramiko.SSHClient()
cli.set_missing_host_key_policy(paramiko.AutoAddPolicy())
cli.connect(HOST, port=PORT, username=USER, key_filename=KEY, timeout=30)
for name, cmd in cmds:
    stdin, stdout, stderr = cli.exec_command(cmd, timeout=30)
    out[name] = (stdout.read().decode("utf-8","replace") + stderr.read().decode("utf-8","replace")).strip()
cli.close()

with io.open(r"D:\workspace-java\lenscabin-platform\_e2e\deploy_diag.txt","w",encoding="utf-8") as f:
    for name in ("admin_log","admin_ps","site_log","site_ps","ports_now"):
        f.write("===== %s =====\n%s\n\n" % (name, out[name]))
print("done")
