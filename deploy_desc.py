#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""部署 mod-merchant jar + C端 product.html（描述图片功能）"""
import paramiko, os, time, stat

HOST, PORT, USER, KEY = "121.229.160.2", 5366, "root", r"C:\Users\Administrator\.ssh\lenscabin_5366_key"
LOCAL_JAR = r"D:\workspace-java\lenscabin-platform\mod-merchant\target\mod-merchant-1.0.0-SNAPSHOT.jar"
LOCAL_PRODUCT = r"D:\workspace-java\lenscabin-platform\product.html"
TS = time.strftime("%Y%m%d-%H%M")

def run(cli, cmd, timeout=120):
    stdin, stdout, stderr = cli.exec_command(cmd, timeout=timeout)
    out = stdout.read().decode("utf-8", "ignore")
    err = stderr.read().decode("utf-8", "ignore")
    return out.strip(), err.strip()

cli = paramiko.SSHClient()
cli.set_missing_host_key_policy(paramiko.AutoAddPolicy())
cli.connect(HOST, port=PORT, username=USER, key_filename=KEY, timeout=30)
sftp = cli.open_sftp()

print("== 1. 上传 jar 到 /tmp ==")
sftp.put(LOCAL_JAR, "/tmp/mod-merchant.jar", callback=lambda a, b: None)
print("jar uploaded")

print("== 2. 上传 product.html 到 /tmp ==")
sftp.put(LOCAL_PRODUCT, "/tmp/product.html", callback=lambda a, b: None)
print("product.html uploaded")

print("== 3. 备份 + 安装 jar ==")
out, err = run(cli, "cp /opt/lenscabin/mod-merchant.jar /opt/lenscabin/mod-merchant.jar.bak-%s && mv /tmp/mod-merchant.jar /opt/lenscabin/mod-merchant.jar && ls -la /opt/lenscabin/mod-merchant.jar" % TS)
print(out, err)

print("== 4. 备份 + 安装 product.html ==")
out, err = run(cli, "cp /www/wwwroot/lenscabin.com/product.html /www/wwwroot/lenscabin.com/product.html.bak-%s && mv /tmp/product.html /www/wwwroot/lenscabin.com/product.html && ls -la /www/wwwroot/lenscabin.com/product.html" % TS)
print(out, err)

print("== 5. 重启 mod-merchant (8090) ==")
out, err = run(cli, "ps -ef | grep mod-merchant | grep -v grep | awk '{print $2}'")
print("old pids:", out, err)
for pid in out.split():
    run(cli, "kill -9 %s" % pid, timeout=30)
time.sleep(3)
out, err = run(cli, "sh -c 'cd /opt/lenscabin && setsid nohup java -jar mod-merchant.jar --spring.profiles.active=prod --spring.config.additional-location=file:/opt/lenscabin/config/application-factory-prod.yml >> logs/merchant.log 2>&1 < /dev/null >/dev/null 2>&1 &' ; echo __STARTED__", timeout=60)
print(out, err)

print("== 6. 健康检查 ==")
for i in range(12):
    time.sleep(5)
    out, err = run(cli, "curl -s -o /dev/null -w '%%{http_code}' http://localhost:8090/merchant/products")
    if out.strip() in ("200", "302"):
        print("merchant UP:", out)
        break
    print("waiting...", out)
else:
    print("MERCHANT NOT UP")
out, err = run(cli, "tail -20 /opt/lenscabin/logs/merchant.log")
print(out, err)

print("== 7. 验证 C端描述页与上传端点 ==")
out, err = run(cli, "curl -s https://lenscabin.com/product.html | grep -c sanitizeDesc")
print("product.html sanitizeDesc count:", out)
out, err = run(cli, "curl -s -o /dev/null -w '%%{http_code}' http://localhost:8090/merchant/media/upload")
print("media/upload http:", out)

sftp.close()
cli.close()
print("DONE")
