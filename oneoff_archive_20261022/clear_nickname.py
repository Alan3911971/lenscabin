# -*- coding: utf-8 -*-
import paramiko, sys

HOST = "121.229.160.2"
PORT = 5366
USER = "root"
KEY = r"C:\Users\Administrator\.ssh\prod_deploy_key"
DB = "lenscabin_com"
DB_USER = "lenscabin_com"
DB_PASS = "${DB_PASSWORD:CHANGE_ME_SEE_SERVER}"

sql = "UPDATE lc_user SET nickname='' WHERE nickname='头像闭环测试'; SELECT ROW_COUNT();"

client = paramiko.SSHClient()
client.set_missing_host_key_policy(paramiko.AutoAddPolicy())
client.connect(HOST, port=PORT, username=USER, key_filename=KEY, timeout=30)
cmd = "mysql -u%s -p'%s' %s -e \"%s\"" % (DB_USER, DB_PASS, DB, sql)
stdin, stdout, stderr = client.exec_command(cmd, timeout=60)
out = stdout.read().decode("utf-8", "ignore")
err = stderr.read().decode("utf-8", "ignore")
print("OUT:", out.strip())
print("ERR:", err.strip()[:500])
client.close()
