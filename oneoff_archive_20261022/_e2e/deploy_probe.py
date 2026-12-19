# -*- coding: utf-8 -*-
"""探查生产服务器三个服务(jar路径/启动方式/端口/日志)"""
import paramiko, io

HOST = "121.229.160.2"; PORT = 5366; USER = "root"
KEY = r"C:\Users\Administrator\.ssh\lenscabin_5366_key"

cmds = [
    ("ps", "ps -eo pid,etime,cmd | grep -E 'java.*(merchant|admin|site-api)' | grep -v grep"),
    ("ls_jars", "ls -la /opt/lenscabin/*.jar 2>/dev/null; ls -la /opt/lenscabin/site-api/*.jar 2>/dev/null; ls -la /opt/lenscabin/admin/*.jar 2>/dev/null"),
    ("ports", "ss -tlnp | grep -E ':(8090|8080|8091|8081|8070|8071|5366)' "),
    ("systemd", "systemctl list-units --type=service | grep -iE 'lenscabin|merchant|admin|site' "),
]

out = {}
cli = paramiko.SSHClient()
cli.set_missing_host_key_policy(paramiko.AutoAddPolicy())
cli.connect(HOST, port=PORT, username=USER, key_filename=KEY, timeout=30)
for name, cmd in cmds:
    stdin, stdout, stderr = cli.exec_command(cmd, timeout=30)
    out[name] = (stdout.read().decode("utf-8", "replace") + stderr.read().decode("utf-8", "replace")).strip()
cli.close()

with io.open(r"D:\workspace-java\lenscabin-platform\_e2e\deploy_probe.txt", "w", encoding="utf-8") as f:
    for name in ("ps", "ls_jars", "ports", "systemd"):
        f.write("===== %s =====\n%s\n\n" % (name, out[name]))
print("done")
