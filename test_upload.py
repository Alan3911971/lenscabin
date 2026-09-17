#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""POST 实测 /merchant/media/upload"""
import base64, paramiko

png = base64.b64decode("iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mP8z8BQDwAEhQGAhKmMIQAAAABJRU5ErkJggg==")
open(r"D:\workspace-java\lenscabin-platform\t1px.png", "wb").write(png)

cli = paramiko.SSHClient()
cli.set_missing_host_key_policy(paramiko.AutoAddPolicy())
cli.connect("121.229.160.2", port=5366, username="root", key_filename=r"C:\Users\Administrator\.ssh\lenscabin_5366_key", timeout=30)
sf = cli.open_sftp()
sf.put(r"D:\workspace-java\lenscabin-platform\t1px.png", "/tmp/t1px.png")
sf.close()
i, o, e = cli.exec_command('curl -s -F "file=@/tmp/t1px.png" http://localhost:8090/merchant/media/upload')
print("RESP:", o.read().decode("utf-8", "ignore")[:600])
i, o, e = cli.exec_command("ls -lt /www/wwwroot/lenscabin.com/uploads/ | head -5")
print(o.read().decode("utf-8", "ignore")[:400])
cli.close()
print("DONE")
