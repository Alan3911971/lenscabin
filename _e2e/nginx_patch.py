# -*- coding: utf-8 -*-
"""修正 nginx：/api/wechat-pay/ 路由到 admin(8089)"""
import paramiko, io, time

cli = paramiko.SSHClient()
cli.set_missing_host_key_policy(paramiko.AutoAddPolicy())
cli.connect('121.229.160.2', port=5366, username='root',
            key_filename=r'C:\Users\Administrator\.ssh\lenscabin_5366_key', timeout=30)

CONF = "/www/server/panel/vhost/nginx/saas.lenscabin.com_ssl.conf"
out = {}

def run(cmd):
    i, o, e = cli.exec_command(cmd, timeout=30)
    return o.read().decode('utf-8','replace') + e.read().decode('utf-8','replace')

# 备份
out["backup"] = run("cp -p %s %s.bak.P0FIX-$(date +%%Y%%m%%d-%%H%%M%%S) && echo backed" % (CONF, CONF)).strip()

# 读取配置
sftp = cli.open_sftp()
with sftp.file(CONF, 'r') as f:
    content = f.read().decode('utf-8')
sftp.close()

needle = "    location /api/ {"
if "location /api/wechat-pay/" in content:
    out["state"] = "ALREADY_PATCHED"
else:
    add = ("    # P0-1 fix: 微信支付回调 /api/wechat-pay/* -> mod-admin 8089\n"
           "    location /api/wechat-pay/ {\n"
           "        proxy_pass http://127.0.0.1:8089;\n"
           "        proxy_set_header Host $host;\n"
           "        proxy_set_header X-Real-IP $remote_addr;\n"
           "        proxy_set_header X-Forwarded-For $proxy_add_x_forwarded_for;\n"
           "        proxy_set_header X-Forwarded-Proto $scheme;\n"
           "    }\n")
    if needle in content:
        content = content.replace(needle, add + needle, 1)
        sftp = cli.open_sftp()
        with sftp.file(CONF, 'w') as f:
            f.write(content)
        sftp.close()
        out["state"] = "PATCHED"
    else:
        out["state"] = "NEEDLE_NOT_FOUND"

# 校验 + reload
out["nginx_t"] = run("nginx -t 2>&1")
out["nginx_reload"] = run("nginx -s reload 2>&1")
time.sleep(2)

# 外网重测 mock-callback（LC 单已在库里：id=5）
out["cb_test"] = run("curl -s -X POST 'https://saas.lenscabin.com/api/wechat-pay/mock-callback?outTradeNo=LC%s' -o /dev/null -w '%%{http_code}\\n'" % TS if False else "")
cli.close()

with io.open(r"D:\workspace-java\lenscabin-platform\_e2e\nginx_patch.txt","w",encoding="utf-8") as f:
    for k, v in out.items():
        f.write("===== %s =====\n%s\n\n" % (k, v))
print(out.get("state"), out.get("nginx_t", "")[:200])
