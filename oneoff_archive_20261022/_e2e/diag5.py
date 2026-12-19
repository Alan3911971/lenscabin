# -*- coding: utf-8 -*-
"""查 nginx 配置 + admin 端口 + site-frontend 转发"""
import paramiko, io

cli = paramiko.SSHClient()
cli.set_missing_host_key_policy(paramiko.AutoAddPolicy())
cli.connect('121.229.160.2', port=5366, username='root',
            key_filename=r'C:\Users\Administrator\.ssh\lenscabin_5366_key', timeout=30)

cmds = {
    "nginx_all": "find /etc/nginx -name '*.conf' -o -name '*.conf.d' 2>/dev/null | head; grep -rn 'proxy_pass' /etc/nginx/ 2>/dev/null | head -30",
    "nginx_list": "nginx -T 2>/dev/null | grep -E 'server_name|proxy_pass|listen' | head -60",
    "admin_port": "cat /opt/lenscabin/config/application-admin-prod.yml | grep -iE 'port|server'",
    "all_java_listen": "ss -tlnp | grep java",
    "curl_cb": "curl -s -X POST 'http://127.0.0.1:8080/api/wechat-pay/mock-callback?outTradeNo=TEST1' -o /dev/null -w '%{http_code}\\n'; curl -s -X POST 'http://127.0.0.1:8090/api/wechat-pay/mock-callback?outTradeNo=TEST1' -o /dev/null -w '%{http_code}\\n'; curl -s -X POST 'http://127.0.0.1:8081/api/wechat-pay/mock-callback?outTradeNo=TEST1' -o /dev/null -w '%{http_code}\\n'",
}
out = {}
for k, c in cmds.items():
    i, o, e = cli.exec_command(c, timeout=30)
    out[k] = (o.read().decode('utf-8','replace') + e.read().decode('utf-8','replace')).strip()
cli.close()
with io.open(r"D:\workspace-java\lenscabin-platform\_e2e\diag5.txt","w",encoding="utf-8") as f:
    for k, v in out.items():
        f.write("===== %s =====\n%s\n\n" % (k, v))
print("done")
