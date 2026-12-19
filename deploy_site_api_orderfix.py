# -*- coding: utf-8 -*-
"""部署 mod-site-api（订单userId容错修复）"""
import paramiko, time
ssh = paramiko.SSHClient()
ssh.set_missing_host_key_policy(paramiko.AutoAddPolicy())
ssh.connect("121.229.160.2", port=5366, username="root", key_filename=r"C:\Users\Administrator\.ssh\lenscabin_5366_key", timeout=30)

def run(cmd, wait=60):
    i,o,e = ssh.exec_command(cmd, timeout=wait)
    try:
        return o.read().decode("utf-8","replace").strip()
    except Exception as ex:
        return str(ex)

print(run("cp /opt/lenscabin/mod-site-api.jar /opt/lenscabin/mod-site-api.jar.bak-$(date +%Y%m%d%H%M) 2>/dev/null; echo backup_ok"))
sftp = ssh.open_sftp()
sftp.put(r"D:\workspace-java\lenscabin-platform\mod-site-api\target\mod-site-api-1.0.0-SNAPSHOT.jar", "/opt/lenscabin/mod-site-api.jar")
sftp.close()
print("uploaded")
print(run("pkill -9 -f 'mod-site-api.jar'; sleep 3; ss -tlnp | grep 8081; echo killed"))
for i in range(6):
    out = run("ss -tlnp | grep 8081")
    if not out.strip():
        print("port 8081 free")
        break
    time.sleep(3)
print(run("cd /opt/lenscabin && setsid nohup java -jar mod-site-api.jar --spring.profiles.active=prod --spring.config.additional-location=file:/opt/lenscabin/config/application-prod.yml >> logs/api.log 2>&1 < /dev/null & disown; echo api_started"))
time.sleep(18)
print("== process ==")
print(run("ps -ef | grep mod-site-api | grep -v grep | head -2"))
print("== log tail ==")
print(run("tail -5 /opt/lenscabin/logs/api.log"))
ssh.close()
print("DONE")
