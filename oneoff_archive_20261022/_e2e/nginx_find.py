# -*- coding: utf-8 -*-
"""找 saas.lenscabin.com nginx 配置文件"""
import paramiko, io

cli = paramiko.SSHClient()
cli.set_missing_host_key_policy(paramiko.AutoAddPolicy())
cli.connect('121.229.160.2', port=5366, username='root',
            key_filename=r'C:\Users\Administrator\.ssh\lenscabin_5366_key', timeout=30)

cmds = {
    "find_conf": "grep -rln 'saas.lenscabin.com' /www/server/nginx/conf/ /www/server/panel/vhost/nginx/ /etc/nginx/ 2>/dev/null; nginx -V 2>&1 | tr ' ' '\\n' | grep -i conf | head",
    "loc_conf": "grep -rn 'saas.lenscabin.com' /www/server/nginx/conf/nginx.conf /www/server/panel/vhost/nginx/*.conf 2>/dev/null | head -5",
}
out = {}
for k, c in cmds.items():
    i, o, e = cli.exec_command(c, timeout=30)
    out[k] = (o.read().decode('utf-8','replace') + e.read().decode('utf-8','replace')).strip()
cli.close()
with io.open(r"D:\workspace-java\lenscabin-platform\_e2e\nginx_find.txt","w",encoding="utf-8") as f:
    for k, v in out.items():
        f.write("===== %s =====\n%s\n\n" % (k, v))
print("done")
