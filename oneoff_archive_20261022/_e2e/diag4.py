# -*- coding: utf-8 -*-
"""看 admin 最近日志（找500异常）"""
import paramiko, io

cli = paramiko.SSHClient()
cli.set_missing_host_key_policy(paramiko.AutoAddPolicy())
cli.connect('121.229.160.2', port=5366, username='root',
            key_filename=r'C:\Users\Administrator\.ssh\lenscabin_5366_key', timeout=30)

cmds = {
    "admin_spring_tail": "tail -50 /opt/lenscabin/logs/lenscabin-admin/spring.log 2>&1",
    "admin_modlog_tail": "tail -30 /opt/lenscabin/logs/mod-admin.log 2>&1",
    "admin_ls": "ls -la /opt/lenscabin/logs/lenscabin-admin/",
}
out = {}
for k, c in cmds.items():
    i, o, e = cli.exec_command(c, timeout=30)
    out[k] = (o.read().decode('utf-8','replace') + e.read().decode('utf-8','replace')).strip()
cli.close()
with io.open(r"D:\workspace-java\lenscabin-platform\_e2e\diag4.txt","w",encoding="utf-8") as f:
    for k, v in out.items():
        f.write("===== %s =====\n%s\n\n" % (k, v))
print("done")
