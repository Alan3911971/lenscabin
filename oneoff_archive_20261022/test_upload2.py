#!/usr/bin/env python3
# -*- coding: utf-8 -*-
import paramiko

cli = paramiko.SSHClient()
cli.set_missing_host_key_policy(paramiko.AutoAddPolicy())
cli.connect("121.229.160.2", port=5366, username="root", key_filename=r"C:\Users\Administrator\.ssh\lenscabin_5366_key", timeout=30)
i, o, e = cli.exec_command('curl -s -w "\\nHTTP:%{http_code}\\n" -F "file=@/tmp/t1px.png" http://localhost:8090/merchant/media/upload ; echo "EXIT:$?"')
print(o.read().decode("utf-8", "ignore")[:800])
i, o, e = cli.exec_command("stat -c '%y %s' /opt/lenscabin/logs/merchant.log ; wc -l /opt/lenscabin/logs/merchant.log")
print(o.read().decode("utf-8", "ignore")[:300])
cli.close()
