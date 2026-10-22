#!/usr/bin/env python3
# -*- coding: utf-8 -*-
import paramiko

c = paramiko.SSHClient()
c.set_missing_host_key_policy(paramiko.AutoAddPolicy())
c.connect("121.229.160.2", port=5366, username="root",
          key_filename=r"C:\Users\Administrator\.ssh\lenscabin_5366_key", timeout=20)
sql = "SELECT store_id, mini_app_id, LEFT(mini_app_secret,6) AS sec6, (mini_app_secret IS NOT NULL AND mini_app_secret<>'') AS has_secret FROM lc_store_wechat_config;"
cmd = "mysql -ulenscabin_com -p${DB_PASSWORD:CHANGE_ME_SEE_SERVER} lenscabin_com -e \"" + sql + "\" 2>/dev/null"
i, o, e = c.exec_command(cmd, timeout=30)
print(o.read().decode(errors="replace"))
err = e.read().decode(errors="replace")
if err:
    print("ERR:", err)
c.close()
