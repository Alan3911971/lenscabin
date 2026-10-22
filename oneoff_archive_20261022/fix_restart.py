# -*- coding: utf-8 -*-
"""收尾：修复 site-api 端口占用并启动；确认 admin 状态"""
import paramiko, time
ssh = paramiko.SSHClient()
ssh.set_missing_host_key_policy(paramiko.AutoAddPolicy())
ssh.connect("121.229.160.2", port=5366, username="root", key_filename=r"C:\Users\Administrator\.ssh\lenscabin_5366_key", timeout=30)

def run(cmd, wait=60):
    i,o,e = ssh.exec_command(cmd, timeout=wait)
    try:
        out = o.read().decode("utf-8","replace")
        err = e.read().decode("utf-8","replace")
    except Exception as ex:
        out, err = str(ex), ""
    return out.strip(), err.strip()

# 1. 强杀占用 8081 的进程
print("== 8081 占用进程 ==")
out,_ = run("ss -tlnp | grep 8081; ps -ef | grep mod-site-api | grep -v grep")
print(out)
out,_ = run("pkill -9 -f 'mod-site-api.jar'; sleep 2; ps -ef | grep mod-site-api | grep -v grep; echo cleaned")
print(out)

# 2. 启动 mod-site-api
cmd = ("cd /opt/lenscabin && setsid nohup java -jar mod-site-api.jar "
       "--spring.profiles.active=prod "
       "--spring.config.additional-location=file:/opt/lenscabin/config/application-prod.yml "
       ">> logs/api.log 2>&1 < /dev/null & disown; echo api_started")
out,_ = run(cmd)
print("api start:", out)
time.sleep(12)
out,_ = run("ss -tlnp | grep 8081 | head -2; echo ---; tail -8 /opt/lenscabin/logs/api.log")
print("api status:\n", out)

# 3. mod-admin 状态
print("== admin ==")
out,_ = run("ps -ef | grep mod-admin | grep -v grep | head -2; ss -tlnp | grep 8089 | head -2")
print(out)
out,_ = run("tail -8 /opt/lenscabin/logs/admin.log")
print("admin log:\n", out)
if "8089" not in out and "8089" not in (lambda s: s)(out):
    # 8089 可能没起来，检查并启动
    out,_ = run("ss -tlnp | grep 8089")
    if not out.strip():
        cmd = ("cd /opt/lenscabin && setsid nohup java -jar mod-admin.jar "
               "--spring.profiles.active=prod "
               "--spring.config.additional-location=file:/opt/lenscabin/config/application-admin-prod.yml "
               ">> logs/admin.log 2>&1 < /dev/null & disown; echo admin_started")
        out,_ = run(cmd)
        print("admin start:", out)
        time.sleep(12)
        out,_ = run("ss -tlnp | grep 8089 | head -2; echo ---; tail -6 /opt/lenscabin/logs/admin.log")
        print("admin status:\n", out)
ssh.close()
print("DONE")
