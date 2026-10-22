# -*- coding: utf-8 -*-
"""补充探查: nginx路由 + 8080进程身份 + admin启动工作目录"""
import paramiko, io

HOST = "121.229.160.2"; PORT = 5366; USER = "root"
KEY = r"C:\Users\Administrator\.ssh\lenscabin_5366_key"

cmds = [
    ("nginx_sites", "grep -rE 'proxy_pass|server_name' /etc/nginx/conf.d/*.conf /etc/nginx/sites-enabled/* 2>/dev/null | head -40"),
    ("p8080", "ps -p 3782657 -o pid,etime,cmd --no-headers 2>/dev/null; ss -tlnp | grep ':8080 '"),
    ("admin_cwd", "ls -l /proc/1424917/cwd 2>/dev/null; cat /proc/1424917/cmdline 2>/dev/null | tr '\\0' ' '"),
    ("merchant_unit", "cat /etc/systemd/system/lenscabin-merchant.service 2>/dev/null; echo ===; cat /etc/systemd/system/lenscabin-api.service 2>/dev/null"),
]

out = {}
cli = paramiko.SSHClient()
cli.set_missing_host_key_policy(paramiko.AutoAddPolicy())
cli.connect(HOST, port=PORT, username=USER, key_filename=KEY, timeout=30)
for name, cmd in cmds:
    stdin, stdout, stderr = cli.exec_command(cmd, timeout=30)
    out[name] = (stdout.read().decode("utf-8","replace") + stderr.read().decode("utf-8","replace")).strip()
cli.close()

with io.open(r"D:\workspace-java\lenscabin-platform\_e2e\deploy_probe2.txt","w",encoding="utf-8") as f:
    for name in ("nginx_sites","p8080","admin_cwd","merchant_unit"):
        f.write("===== %s =====\n%s\n\n" % (name, out[name]))
print("done")
