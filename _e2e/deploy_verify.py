# -*- coding: utf-8 -*-
"""验证 admin 是否已启动 + site-api Started + merchant"""
import paramiko, io, time

HOST = "121.229.160.2"; PORT = 5366; USER = "root"
KEY = r"C:\Users\Administrator\.ssh\lenscabin_5366_key"

cli = paramiko.SSHClient()
cli.set_missing_host_key_policy(paramiko.AutoAddPolicy())
cli.connect(HOST, port=PORT, username=USER, key_filename=KEY, timeout=30)
out = {}

def run(cmd, timeout=40):
    stdin, stdout, stderr = cli.exec_command(cmd, timeout=timeout)
    return stdout.read().decode("utf-8","replace") + stderr.read().decode("utf-8","replace")

out["admin_ps"] = run("ps -eo pid,etime,cmd | grep 'mod-admin' | grep -v grep") or "(无进程)"
out["admin_log"] = run("tail -30 /opt/lenscabin/logs/mod-admin.log 2>&1") or "(无日志)"
out["site_started"] = run("grep -E 'Started|Tomcat started on port' /opt/lenscabin/logs/api.log | tail -3") or "(未见Started)"
out["site_http"] = run("curl -s -o /dev/null -w 'site_root=%{http_code}\\n' http://127.0.0.1:8081/")
out["merchant_http"] = run("curl -s -o /dev/null -w 'merchant_root=%{http_code}\\n' http://127.0.0.1:8090/")
out["ports"] = run("ss -tlnp | grep -E ':(8080|8081|8090)'")

cli.close()
with io.open(r"D:\workspace-java\lenscabin-platform\_e2e\deploy_verify.txt","w",encoding="utf-8") as f:
    for k, v in out.items():
        f.write("===== %s =====\n%s\n\n" % (k, v))
print("done")
